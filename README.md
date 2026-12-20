# Tally

Tally is an Android app that counts the data your phone uses on Wi-Fi, warns you before a daily limit is reached, and can block the connection once it is.

It counts traffic the way a packet capture tool does: by running a local VPN on the device and measuring everything that passes through it. Nothing leaves the phone, there is no account, no server and no analytics.

Tally is meant to be sideloaded as an APK. It is currently not published on Google Play.

## Features

- Exact Wi-Fi data counter, upload and download, persisted across restarts
- Configurable daily limit (default 4 GB) in GB (1000^3) or GiB (1024^3)
- Daily reset at a chosen time, in the phone's time zone or at a fixed UTC offset
- Warning notifications at custom percentages of the limit (default 50, 75 and 90 percent) and at the limit itself
- Three behaviours at the limit: warn only, soft limiter, or full block
- Soft limiter: above its own threshold only chosen apps keep internet access
- Per-app usage list, sorted by traffic, and a chart of the last 7 days
- Colour-coded progress bar and "data left" in the notification and on the home screen
- Quick Settings tile showing the share of the limit that is used
- Optional reminder when the VPN stops on its own or is off after a restart
- IPv4 and IPv6, selectable or automatic

## Screens and settings

| Setting | Default | Notes |
| --- | --- | --- |
| Daily limit | 4 GB | Any positive value |
| Units | GB (1000^3) | Switch to GiB (1024^3) if your provider counts that way |
| Warning percentages | 50, 75, 90 | Comma separated list; the limit itself (100%) always warns |
| Reset time | 00:00 | Hour and minute |
| Reset time zone | Phone's time zone | Can be a fixed UTC offset |
| When the limit is reached | Warn only | Warn only, Soft limiter, or Hard |
| Soft limiter threshold | 3.85 GB | Either an absolute value or a percentage of the daily limit (default 95%) |
| Allowed apps | none | Apps that keep internet while the soft limiter is on |
| IP version | Auto | Auto, IPv4 only, IPv6 only, IPv4 and IPv6; applied at the next VPN start |
| Counter in notification | On | Can be hidden |
| Remind me when the VPN is off | Off | Notification if the VPN stops unexpectedly or is off after a reboot |

## How it works

### The VPN as a measuring point

Tally registers a `VpnService` and routes all traffic of the device into a TUN interface (`0.0.0.0/0`, and `::/0` when IPv6 is on). Its own package is excluded from the VPN, so it never counts itself and cannot create a traffic loop.

The packets read from the TUN are not forwarded by the kernel. A native engine, written in C on top of [zdtun](https://github.com/emanuele-f/zdtun) (the user space TCP/UDP/ICMP forwarding library from PCAPdroid), terminates each flow and opens a real socket to the destination. Every socket is passed to `VpnService.protect()` so it bypasses the VPN and goes out over the real network. Replies travel the opposite way: real socket, zdtun, TUN.

Counting happens at the TUN, in `cb_account_packet`. Every IP packet that enters or leaves the tunnel adds its length to an atomic upload or download counter, and, with the owner of the flow known, to a per-app slot. A Kotlin ticker drains the counters once per second and adds them to the persisted usage, but only while a Wi-Fi network is up (it watches networks with `TRANSPORT_WIFI` and `NET_CAPABILITY_NOT_VPN` through `ConnectivityManager`). Mobile data is never counted.

### Per-app attribution

When a new flow appears, the engine calls back into Kotlin, which asks `ConnectivityManager.getConnectionOwnerUid()` for the owning uid (both IPv4 and IPv6 variants are supported). The uid is stored with the zdtun connection and used for per-app accounting and for blocking decisions. Flows whose owner Android does not report end up in an "Unknown" bucket. Uids are mapped to names and icons in the UI through `PackageManager`.

### Blocking

The engine has three block modes, switched by the service according to the usage:

- **None**: everything is forwarded.
- **Soft**: a new flow is dropped unless its uid is on the allow list. DNS (ports 53 and 853) stays open for everyone, otherwise allowed apps could not resolve names.
- **Hard**: every new flow is dropped.

When a mode becomes stricter, the engine also sweeps the connections that are already open and closes the disallowed ones (zdtun sends a TCP RST), so the effect is visible within about a second and does not wait for the old connections to end.

Blocking is applied only while Wi-Fi is up. The block is lifted automatically at the next daily reset.

### Daily reset

A reset moment is computed from the configured time and time zone. The usage store keeps an "anchor" (the last reset boundary that was handled), and a reset happens when a newer boundary has passed. The check runs on every tick and when the app comes to the foreground, so a reset is also caught up after the VPN was off. If the phone changes its time zone, the anchor is moved instead of resetting, because the wall clock jumped but no day has passed. Finished periods are stored as the daily history for the chart.

### IPv6

The tunnel carries only the IP versions it is configured for, and a version that is not routed into the tunnel is unreachable for the apps. In Auto mode IPv6 is added only when the Wi-Fi network has a global IPv6 address and an IPv6 default route, so apps do not try IPv6 first and wait for it to fail. IPv4 stays on in every mode except "IPv6 only". DNS servers are taken from the real network, filtered to the versions that are carried; link-local IPv6 servers are skipped because a tunnel cannot provide the needed scope.

### Persistence and reliability

- Settings and usage are stored in `SharedPreferences`. Usage writes are throttled to one every few seconds and flushed on stop.
- The service runs in the foreground (`specialUse` foreground service type) and is restarted by the system if it is killed.
- Alerts are remembered per period, so a warning is shown once even if the app restarts.

## Accuracy and limitations

- The counter measures IP packets at the tunnel. It includes IP and transport headers, but not Wi-Fi link-layer overhead or retransmissions below the VPN. A provider's figure, or the one in Android's data usage screen, can differ by a small margin, since every counter measures at a different layer.
- Only one VPN can be active on Android at a time. Tally does not work together with another VPN.
- Only Wi-Fi is counted and blocked. This is intentional.
- DNS traffic stays open in the soft limiter. Encrypted DNS over HTTPS is not distinguished from other HTTPS traffic.
- Flows to link-local IPv6 addresses (`fe80::/10`) are dropped by the forwarding library, because they need a scope that cannot be recovered from a tunneled packet.
- Android may stop a VPN, for example when the user turns it off in system settings or another VPN takes over. Tally can remind you about that (optional), but cannot restart it on its own, because starting a VPN needs the app to be opened.
- The app does not request the broad package visibility permission. Apps that Android hides from it (for example system components, or apps without a launcher icon) appear in the usage list by their package name or as system services.

## Privacy

Tally has no network code of its own. It does not send traffic, usage figures or app lists anywhere. All data stays in the app's private storage and can be removed by clearing the app's data. The VPN is local: the traffic of other apps passes through the app's own forwarding engine on the device and then straight out over the real network.

## Building

Requirements:

- Android Studio with the Android SDK, the NDK and CMake installed (SDK Manager, SDK Tools tab)
- minSdk 31 (Android 12), targeting recent Android versions
- The project uses Kotlin, Jetpack Compose and a native library built with CMake. The native code is currently built for `arm64-v8a`.

Steps:

1. Clone the repository and open it in Android Studio.
2. Let Gradle sync finish. The native library (`libtally.so`) is built automatically.
3. Run the `app` configuration on a device or an emulator. For a release APK use Build, Generate App Bundles or APKs, Generate APKs, choose `release` and sign it with your own keystore.

## Project layout

```
app/src/main/
  cpp/
    vpncore.c          native engine: TUN loop, accounting, blocking
    zdtun/             vendored zdtun (see PATCHES.md and COPYING)
    CMakeLists.txt
  java/com/snefee/tally/
    vpn/               VpnService, JNI wrapper, boot receiver, Quick Settings tile
    data/              settings, usage and history store, reset schedule, engine state
    net/               Wi-Fi monitoring, interface counters
    ui/                Compose screens
    util/              formatting helpers
```

## Acknowledgements

Tally stands on [zdtun](https://github.com/emanuele-f/zdtun) by Emanuele Faranda, the library behind [PCAPdroid](https://github.com/emanuele-f/PCAPdroid). The idea of measuring traffic through a local VPN comes from the same line of tools. Tally is an independent project and is not affiliated with PCAPdroid.

The only change to the vendored library is listed in `app/src/main/cpp/zdtun/PATCHES.md`.

## License

Tally is free software, licensed under the GNU General Public License, version 3 or (at your option) any later version. See [LICENSE](LICENSE).

The bundled zdtun library is licensed under the GNU Lesser General Public License, version 3 or later (see `app/src/main/cpp/zdtun/COPYING`). Third-party code under `zdtun/third_party` keeps its own license.

The app bundles two fonts, [Manrope](https://fonts.google.com/specimen/Manrope) and [JetBrains Mono](https://www.jetbrains.com/lp/mono/), both licensed under the SIL Open Font License 1.1.

## AI disclosure

Tally was written almost entirely with the help of Claude, an AI assistant made by Anthropic. The design discussions, the Kotlin and C code and the documentation were produced in conversation with it, and then built, tested and adjusted by the author on a real device.

The native engine has been exercised with host-side tests and on-device use, but the project has not had an independent security review. If you rely on the blocking features or on the exact figures, test them in your own setup first, and please report problems as issues.
