package com.soundpeatsmac.android

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * The control channel to the Air5. It opens only while the earbuds are already
 * in use by this phone, so it never takes them from another device. Everything
 * except connecting, reading and writing runs on the main thread.
 */
@SuppressLint("MissingPermission") // start() checks it
class EarbudLink(private val context: Context, private val listener: Listener) {
    interface Listener {
        /** The earbuds were connected to, or left, this phone. */
        fun onPresent(present: Boolean)
        fun onOpened()
        fun onClosed()
        fun onData(data: ByteArray)
    }

    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java).adapter
    private val profiles = mutableMapOf<Int, BluetoothProfile>()
    private val check = Runnable { check() }
    private val open = Runnable { open() }
    private var started = false
    private var device: BluetoothDevice? = null
    private var socket: BluetoothSocket? = null
    private var attempt = 0 // identifies the current connection; older ones are ignored

    var failures = 0
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            main.removeCallbacks(check)
            main.postDelayed(check, 300)
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (!started) { adapter?.closeProfileProxy(profile, proxy); return }
            profiles[profile] = proxy
            check()
        }
        override fun onServiceDisconnected(profile: Int) {
            profiles -= profile
            check()
        }
    }

    fun start() {
        if (started || adapter == null || !allowed(context)) return
        started = true
        val filter = IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED).apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        // Exported because the Bluetooth process sends these; only the system can.
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        adapter.getProfileProxy(context, profileListener, BluetoothProfile.A2DP)
        adapter.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET)
    }

    fun stop() {
        if (started) {
            started = false
            context.unregisterReceiver(receiver)
            profiles.forEach { (id, proxy) -> adapter?.closeProfileProxy(id, proxy) }
            profiles.clear()
            main.removeCallbacks(check)
            leave()
        }
        writer.shutdown()
    }

    /** Tries again now instead of at the next retry. */
    fun retry() {
        if (device == null || socket != null || failures == 0) return
        main.removeCallbacks(open)
        open()
    }

    fun write(data: ByteArray) {
        val to = socket ?: return
        if (writer.isShutdown) return
        writer.execute {
            try { to.outputStream.write(data) }
            catch (e: IOException) { to.closeQuietly() } // the reader notices and reconnects
        }
    }

    private fun check() {
        if (!started) return
        val found = try {
            profiles.values.firstNotNullOfOrNull { profile ->
                profile.connectedDevices.firstOrNull { it.name.equals(NAME, ignoreCase = true) }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Bluetooth permission was removed")
            null
        }
        if (found == null) return leave()
        if (found == device) return
        leave()
        device = found
        Log.i(TAG, "earbuds connected to this phone")
        listener.onPresent(true)
        main.postDelayed(open, 500)
    }

    private fun leave() {
        if (device == null) return
        Log.i(TAG, "earbuds left")
        device = null
        failures = 0
        main.removeCallbacks(open)
        drop()
        listener.onPresent(false)
    }

    private fun drop() {
        attempt++
        val old = socket ?: return
        socket = null
        old.closeQuietly()
        listener.onClosed()
    }

    private fun open() {
        val to = device ?: return
        if (socket != null) return
        val id = ++attempt
        thread(name = "earbuds") { connect(id, to) }
    }

    private fun connect(id: Int, to: BluetoothDevice) {
        var s: BluetoothSocket? = null
        try {
            val opened = to.createRfcommSocketToServiceRecord(SERIAL_PORT)
            s = opened
            opened.connect()
            main.post { opened(id, opened) }
            val buffer = ByteArray(1024)
            while (true) {
                val count = opened.inputStream.read(buffer)
                if (count < 0) throw IOException("end of stream")
                val data = buffer.copyOf(count)
                main.post { if (id == attempt) listener.onData(data) }
            }
        } catch (e: IOException) {
            s?.closeQuietly()
            main.post { lost(id, e) }
        } catch (e: SecurityException) {
            s?.closeQuietly()
            main.post { lost(id, e) }
        }
    }

    private fun opened(id: Int, s: BluetoothSocket) {
        if (id != attempt) return s.closeQuietly()
        Log.i(TAG, "control channel open")
        socket = s
        failures = 0
        listener.onOpened()
    }

    private fun lost(id: Int, why: Exception) {
        if (id != attempt) return
        failures++
        Log.i(TAG, "control channel closed (${why.message}), failure $failures")
        drop()
        listener.onPresent(true) // the status text may have changed
        main.postDelayed(open, (3000L * failures).coerceAtMost(30_000))
    }

    private fun BluetoothSocket.closeQuietly() {
        try { close() } catch (_: IOException) { }
    }

    companion object {
        private const val TAG = "SoundpeatsLink"
        private const val NAME = "SOUNDPEATS Air5"
        private val SERIAL_PORT = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        fun allowed(context: Context) =
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
