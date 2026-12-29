// Soundpeats Mac: the app shell.
//
// A menu bar (tray) icon with a popover window. The earbud logic and the UI
// both live in the web view (../web); this shell provides what a web page
// can't: the tray, the window, system symbols, Open at Login
// and the Bluetooth transport.

mod bridge;
mod commands;
mod island;
mod login_item;
mod platform;
mod popover;
mod tray;

use tauri::{AppHandle, Manager, RunEvent};

/// The product name (from the Tauri config).
pub fn app_name(app: &AppHandle) -> String {
    app.package_info().name.clone()
}

fn main() {
    let mut app = tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .manage(popover::PopoverState::default())
        .manage(island::State::default())
        .invoke_handler(tauri::generate_handler![
            commands::init,
            commands::set_height,
            commands::set_island_mode,
            commands::set_island_hit,
            commands::placement,
            commands::set_placement,
            commands::dismiss_panel,
            commands::set_tooltip,
            commands::open_bluetooth_settings,
            commands::quit,
            commands::bridge_connection,
            commands::bridge_write,
        ])
        .on_menu_event(|app, event| tray::handle_menu_event(app, event.id().as_ref()))
        .on_window_event(popover::on_window_event)
        .setup(|app| {
            let handle = app.handle().clone();

            login_item::enable_on_first_run(&handle);
            app.manage(bridge::Bridge::start(&handle));
            tray::create(&handle)?;
            island::start(&handle);

            // Dev convenience: SOUNDPEATS_OPEN=1 npm start opens the popover on launch.
            if std::env::var_os("SOUNDPEATS_OPEN").is_some() {
                std::thread::spawn(move || {
                    std::thread::sleep(std::time::Duration::from_millis(800));
                    let app = handle.clone();
                    let _ = handle.run_on_main_thread(move || popover::show(&app, None));
                });
            }
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("failed to start Soundpeats Mac");

    // Menu bar only: no Dock icon. This has to happen before the event loop
    // starts (not in `setup`, which runs after launch): macOS only lets a
    // window appear over another app's full-screen Space if the app was
    // already an accessory app when the window was created.
    app.set_activation_policy(tauri::ActivationPolicy::Accessory);

    app.run(|app, event| {
        // Close the Bluetooth channel cleanly; otherwise the earbuds keep it
        // open and refuse the next connection.
        if let RunEvent::Exit = event {
            app.state::<bridge::Bridge>().stop();
        }
    });
}
