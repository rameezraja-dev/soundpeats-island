// soundpeats-bridge: a tiny Bluetooth transport for Soundpeats Mac.
//
// Finds the connected SOUNDPEATS Air5 and relays its control packets over
// stdio as JSON lines. It knows nothing about the earbud protocol itself; that
// lives in web/core/.
//
// stdout events:  {"type":"connected","name":"…","address":"…"}
//                 {"type":"data","hex":"ff…"}
//                 {"type":"disconnected"}
//                 {"type":"log","message":"…"}
// stdin commands: {"type":"write","hex":"ff…"}
//                 {"type":"quit"}   close the channel cleanly and exit
// EOF on stdin, SIGTERM, SIGINT and SIGHUP also close cleanly.
//
// It also exits when the earbuds disconnect; the app shell starts it again.

import CoreAudio
import CoreBluetooth
import Foundation
import IOBluetooth

let earbudsName = "SOUNDPEATS Air5"
// The earbuds answer on the standard serial port service (SPP over RFCOMM).
let serialPortUUID = IOBluetoothSDPUUID(uuid16: 0x1101)
let scanInterval: TimeInterval = 3
let idleScanInterval: TimeInterval = 12
let debug = ProcessInfo.processInfo.environment["SOUNDPEATS_DEBUG"] != nil

func emit(_ object: [String: Any]) {
    guard let data = try? JSONSerialization.data(withJSONObject: object) else { return }
    FileHandle.standardOutput.write(data)
    FileHandle.standardOutput.write("\n".data(using: .utf8)!)
}

func log(_ message: String) { emit(["type": "log", "message": message]) }

func hexString(_ bytes: UnsafeBufferPointer<UInt8>) -> String {
    bytes.map { String(format: "%02x", $0) }.joined()
}

func bytes(fromHex hex: String) -> [UInt8]? {
    guard hex.count % 2 == 0 else { return nil }
    var out = [UInt8]()
    out.reserveCapacity(hex.count / 2)
    var index = hex.startIndex
    while index < hex.endIndex {
        let next = hex.index(index, offsetBy: 2)
        guard let byte = UInt8(hex[index..<next], radix: 16) else { return nil }
        out.append(byte)
        index = next
    }
    return out
}

func describe(_ status: IOReturn) -> String {
    let code = String(format: "0x%08X", UInt32(bitPattern: status))
    switch status {
    case kIOReturnError: return "\(code) general error"
    case kIOReturnBusy: return "\(code) busy"
    case kIOReturnTimeout: return "\(code) timeout"
    case kIOReturnNotOpen: return "\(code) not open"
    case kIOReturnNoDevice: return "\(code) no device"
    default: return code
    }
}

func globalAudioProperty(_ selector: AudioObjectPropertySelector) -> AudioObjectPropertyAddress {
    AudioObjectPropertyAddress(mSelector: selector,
                               mScope: kAudioObjectPropertyScopeGlobal,
                               mElement: kAudioObjectPropertyElementMain)
}

// Addresses ("aa-bb-…") of the Bluetooth devices macOS has as audio devices.
// macOS 27.3 can report isConnected() == false for earbuds that are playing.
func bluetoothAudioAddresses() -> Set<String> {
    let system = AudioObjectID(kAudioObjectSystemObject)
    var devices = globalAudioProperty(kAudioHardwarePropertyDevices)
    var size: UInt32 = 0
    guard AudioObjectGetPropertyDataSize(system, &devices, 0, nil, &size) == noErr, size > 0 else { return [] }
    var ids = [AudioObjectID](repeating: 0, count: Int(size) / MemoryLayout<AudioObjectID>.size)
    guard AudioObjectGetPropertyData(system, &devices, 0, nil, &size, &ids) == noErr else { return [] }

    var addresses = Set<String>()
    for id in ids {
        var transport: UInt32 = 0
        var transportType = globalAudioProperty(kAudioDevicePropertyTransportType)
        size = UInt32(MemoryLayout<UInt32>.size)
        guard AudioObjectGetPropertyData(id, &transportType, 0, nil, &size, &transport) == noErr,
              transport == kAudioDeviceTransportTypeBluetooth else { continue }
        var uid: Unmanaged<CFString>?
        var deviceUID = globalAudioProperty(kAudioDevicePropertyDeviceUID)
        size = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
        guard AudioObjectGetPropertyData(id, &deviceUID, 0, nil, &size, &uid) == noErr,
              let value = uid?.takeRetainedValue() as String? else { continue }
        // "AA-BB-CC-DD-EE-FF:output"
        addresses.insert(value.prefix { $0 != ":" }.lowercased())
    }
    return addresses
}

final class Bridge: NSObject, IOBluetoothRFCOMMChannelDelegate {
    private var channel: IOBluetoothRFCOMMChannel?
    private var opening = false
    private var servicesRequested = false
    private var openFailures = 0
    private var shuttingDown = false
    private var scanSummary = ""
    private var scanTimer: Timer?
    private var connectObserver: IOBluetoothUserNotification?

    func start() {
        connectObserver = IOBluetoothDevice.register(
            forConnectNotifications: self, selector: #selector(deviceConnected(_:device:)))
        // Earbuds arriving as an audio device also count, in case macOS sends no notification.
        var devices = globalAudioProperty(kAudioHardwarePropertyDevices)
        AudioObjectAddPropertyListenerBlock(AudioObjectID(kAudioObjectSystemObject), &devices, .main) { [weak self] _, _ in
            self?.scheduleScan(after: 0.5)
        }
        scan()
    }

    @objc private func deviceConnected(_ notification: IOBluetoothUserNotification, device: IOBluetoothDevice) {
        // Give macOS time to register the connection and publish its services.
        DispatchQueue.main.async { [weak self] in self?.scheduleScan(after: 0.5) }
    }

    private func scheduleScan(after delay: TimeInterval) {
        guard !shuttingDown else { return }
        scanTimer?.invalidate()
        let timer = Timer.scheduledTimer(withTimeInterval: delay, repeats: false) { [weak self] _ in self?.scan() }
        timer.tolerance = delay * 0.15
        scanTimer = timer
    }

    // Opens the control channel once the earbuds are in use by this Mac.
    // Opening it to earbuds that are merely paired would connect them, taking
    // them away from a phone.
    private func scan() {
        guard !shuttingDown, !opening, channel == nil else { return }
        let paired = IOBluetoothDevice.pairedDevices() as? [IOBluetoothDevice] ?? []
        let audio = bluetoothAudioAddresses()
        let earbuds = paired.first {
            $0.name?.caseInsensitiveCompare(earbudsName) == .orderedSame
                && ($0.isConnected() || audio.contains($0.addressString?.lowercased() ?? ""))
        }
        if debug {
            let summary = "Bluetooth authorization \(CBManager.authorization.rawValue), paired \(paired.count), earbuds \(earbuds == nil ? "not connected" : "connected")"
            if summary != scanSummary {
                log(summary)
                scanSummary = summary
            }
        }
        guard let earbuds else {
            servicesRequested = false
            openFailures = 0
            // Notifications cover new connections once Bluetooth access is granted.
            scheduleScan(after: CBManager.authorization == .allowedAlways ? idleScanInterval : scanInterval)
            return
        }
        if !open(earbuds) { scheduleScan(after: scanInterval) }
    }

    private func open(_ device: IOBluetoothDevice) -> Bool {
        var id: BluetoothRFCOMMChannelID = 0
        guard let record = device.getServiceRecord(for: serialPortUUID),
              record.getRFCOMMChannelID(&id) == kIOReturnSuccess else {
            if !servicesRequested {
                servicesRequested = true
                device.performSDPQuery(nil)
            }
            return false
        }
        var opened: IOBluetoothRFCOMMChannel?
        // Timers and notifications still run while this waits, so keep another
        // scan from opening a second channel.
        opening = true
        let status = device.openRFCOMMChannelSync(&opened, withChannelID: id, delegate: self)
        opening = false
        guard status == kIOReturnSuccess, let opened else {
            openFailures += 1
            log("Could not open the control channel (\(describe(status))), attempt \(openFailures)")
            // The channel id may have moved: refresh the service record.
            if openFailures == 1 { device.performSDPQuery(nil) }
            return false
        }
        openFailures = 0
        channel = opened
        emit(["type": "connected", "name": device.name ?? earbudsName, "address": device.addressString ?? ""])
        return true
    }

    // Close the channel properly so the earbuds accept a new one next launch.
    func shutdown() {
        guard !shuttingDown else { return }
        shuttingDown = true
        scanTimer?.invalidate()
        connectObserver?.unregister()
        if let channel {
            self.channel = nil
            channel.setDelegate(nil)
            channel.close()
            emit(["type": "disconnected"])
        }
        // Give the Bluetooth stack a moment to send the disconnect.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { exit(0) }
    }

    func write(hex: String) {
        guard var data = bytes(fromHex: hex), !data.isEmpty, let channel else { return }
        let status = data.withUnsafeMutableBytes { buffer in
            channel.writeSync(buffer.baseAddress, length: UInt16(buffer.count))
        }
        if status != kIOReturnSuccess { log("Write failed (\(describe(status)))") }
    }

    // MARK: IOBluetoothRFCOMMChannelDelegate

    func rfcommChannelData(_ rfcommChannel: IOBluetoothRFCOMMChannel!,
                           data dataPointer: UnsafeMutableRawPointer!,
                           length dataLength: Int) {
        guard rfcommChannel === channel else { return }
        let buffer = UnsafeBufferPointer(start: dataPointer.assumingMemoryBound(to: UInt8.self),
                                         count: dataLength)
        emit(["type": "data", "hex": hexString(buffer)])
    }

    func rfcommChannelClosed(_ rfcommChannel: IOBluetoothRFCOMMChannel!) {
        guard rfcommChannel === channel else { return }
        channel = nil
        emit(["type": "disconnected"])
        // Start over in a new process (the app shell restarts the helper).
        // IOBluetooth keeps the old channel object and reopens it by itself
        // when the earbuds return; a channel opened here would then share its
        // connection, but the replies would only reach the old object.
        shutdown()
    }
}

let bridge = Bridge()

// Quit cleanly on signals (app quit, Ctrl-C, terminal closed).
var signalSources: [DispatchSourceSignal] = []
// Signals and stdin are watched off the main queue, because IOBluetooth blocks
// the main thread while macOS asks for Bluetooth permission. Leave cleanly
// through the main queue, but leave regardless if it doesn't answer, so the
// helper can never outlive the app.
let lifecycleQueue = DispatchQueue(label: "soundpeats-bridge.lifecycle")
func requestExit() {
    DispatchQueue.main.async { bridge.shutdown() }
    lifecycleQueue.asyncAfter(deadline: .now() + 2) { _exit(0) }
}

// A pipe read can end in the middle of a JSON command. Process complete lines on the main queue.
var pendingInput = Data()
func consumeInput(_ chunk: Data) {
    pendingInput.append(chunk)
    while let newline = pendingInput.firstIndex(of: 0x0a) {
        let line = pendingInput[..<newline]
        pendingInput.removeSubrange(...newline)
        guard let json = try? JSONSerialization.jsonObject(with: line) as? [String: Any] else { continue }
        switch json["type"] as? String {
        case "quit": bridge.shutdown(); return
        case "write": if let hex = json["hex"] as? String { bridge.write(hex: hex) }
        default: break
        }
    }
}

@main
enum BridgeMain {
    static func main() {
        for sig in [SIGTERM, SIGINT, SIGHUP] {
            signal(sig, SIG_IGN)
            let source = DispatchSource.makeSignalSource(signal: sig, queue: lifecycleQueue)
            source.setEventHandler { requestExit() }
            source.resume()
            signalSources.append(source)
        }

        FileHandle.standardInput.readabilityHandler = { handle in
            let chunk = handle.availableData
            if chunk.isEmpty {
                handle.readabilityHandler = nil
                requestExit()
                return
            }
            DispatchQueue.main.async { consumeInput(chunk) }
        }

        bridge.start()
        RunLoop.main.run()
    }
}
