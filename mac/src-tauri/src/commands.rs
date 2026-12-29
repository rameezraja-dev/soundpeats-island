// Commands the web view calls (see web/platform/shell.js).

use std::collections::BTreeMap;

use serde::Serialize;
use serde_json::Value;
use tauri::{AppHandle, State, WebviewWindow};
use tauri_plugin_opener::OpenerExt;

use crate::{app_name, bridge::Bridge, platform, popover, tray};

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct InitInfo {
    app_name: String,
    /// This build's version, e.g. "0.2.0" (from package.json).
    app_version: String,
    /// System symbols as image data URLs, used as CSS masks.
    symbols: BTreeMap<&'static str, Option<String>>,
    island: Option<crate::island::Presentation>,
}

#[tauri::command]
pub fn init(app: AppHandle) -> InitInfo {
    InitInfo {
        app_name: app_name(&app),
        app_version: app.package_info().version.to_string(),
        symbols: platform::symbols(),
        island: crate::island::presentation(&app),
    }
}

/// Keeps the window as tall as the panel's content.
#[tauri::command]
pub fn set_height(app: AppHandle, window: WebviewWindow, height: f64, preview: Option<f64>) {
    let handle = app.clone();
    let _ = app.run_on_main_thread(move || popover::set_height(&handle, &window, height, preview));
}

#[tauri::command]
pub fn set_island_mode(app: AppHandle, mode: String) {
    use crate::island::{self, Mode};
    let mode = match mode.as_str() {
        "compact" => Mode::Compact,
        "preview" => Mode::Preview,
        "expanded" => Mode::Expanded,
        _ => return,
    };
    let handle = app.clone();
    let _ = app.run_on_main_thread(move || { island::set_mode(&handle, mode); });
}

/// Where the app lives and whether the user has said so, or null without a notch.
#[tauri::command]
pub async fn placement(app: AppHandle) -> Option<Value> {
    let (send, receive) = std::sync::mpsc::channel();
    let handle = app.clone();
    // AppKit only describes the screens on the main thread.
    app.run_on_main_thread(move || { let _ = send.send(crate::island::placement(&handle)); }).ok()?;
    receive.recv().ok()?
}

#[tauri::command]
pub fn set_placement(app: AppHandle, placement: String) {
    let in_menu_bar = match placement.as_str() {
        "island" => false,
        "menubar" => true,
        _ => return,
    };
    let handle = app.clone();
    let _ = app.run_on_main_thread(move || crate::island::set_placement(&handle, in_menu_bar));
}

/// The size the island is settling to, so only that shape takes the mouse.
#[tauri::command]
pub fn set_island_hit(app: AppHandle, width: f64, height: f64) {
    let handle = app.clone();
    let _ = app.run_on_main_thread(move || crate::island::set_hit_size(&handle, width, height));
}

#[tauri::command]
pub fn dismiss_panel(app: AppHandle) {
    let handle = app.clone();
    let _ = app.run_on_main_thread(move || popover::hide(&handle));
}

#[tauri::command]
pub fn set_tooltip(app: AppHandle, text: String) {
    tray::set_tooltip(&app, &text);
}

#[tauri::command]
pub fn open_bluetooth_settings(app: AppHandle) {
    if let Err(err) = app.opener().open_url("x-apple.systempreferences:com.apple.BluetoothSettings", None::<&str>) {
        eprintln!("[shell] could not open Bluetooth Settings: {err}");
    }
}

#[tauri::command]
pub fn quit(app: AppHandle) {
    app.exit(0);
}

/// The connected earbuds ({ name, address }), or null.
#[tauri::command]
pub fn bridge_connection(bridge: State<Bridge>) -> Option<Value> {
    bridge.connection()
}

/// Sends raw bytes (hex) to the earbuds.
#[tauri::command]
pub fn bridge_write(bridge: State<Bridge>, hex: String) {
    bridge.write(&hex);
}
