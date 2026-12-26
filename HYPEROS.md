# LibrePods H3.8 · HyperOS

Use only the signed **LibrePods-HyperOS-H3.8** artifact. The build job's inputs
carry ephemeral certificates. H3.8 updates the installed H3.7 package in place.
The stock full screen remains active when AACP connects. The H3.8 dashboard
replaces the disconnected screen for devices that used the compatibility bypass.

## BLE test on the phone

- Open the case nearby. H3.8 accepts Apple proximity frames for 3620 and 3020.
  The only nearby source previews automatically. Choose a source manually for
  notifications, playback or recording. IDs identify temporary broadcasts,
  not verified ownership. If automatic matching fails, select the new source manually.
- Signal strength is the median of up to nine samples. Readings are per source
  and in memory until service exit. Missing charge preserves the last reading
  with its age. Two agreeing readings with case context establish a new case
  level. A dash for the lid means no reliable case information.
- Playback control defaults off. Enable only on your own source and audio route.
  Test the player first using the manual pause button. Start with both earbuds worn. A stable change triggers a timer (350 ms for removal, 650 ms for return). A contradictory packet cancels the pending action. Gaps alone no longer disarm playback. Resume requires
  a recent app pause request (30 seconds). It cannot prove which player received
  the command or distinguish every manual intervention.
- Select one source and use Troubleshooting to start recording. Tap action
  markers, stop and export CSV. Up to 1800 rows plus the connection trace.
  Public bytes 2–10 are retained, never device addresses or private payloads.
  Check left-only and right-only wearing, then both in the case with lid open
  and shut. A numeric socket code is included if Android provides one.
- L2CAP failure is still possible. BLE mode does not enable ANC controls.

## Update process

Review the source and run the existing Android workflow (do not reset its
run counter). H3.8 uses 200000000 + 2 * run number + 1. Keep the previous signed
APK outside the checkout. Sign input-1.apk using bash tools/sign-hyperos.sh
with arguments input, new output and previous signed APK. KEY_DIR points to
the protected private signing folder. APKSIGNER_JAR and AAPT2 point to Build
Tools 36. Do not commit any credentials or signing material other than the
public APK delta. Check package name, certificate and version. Create bsdiff
from the input to the signed file, round-trip it with bspatch and cmp, then
base64 encode into distribution/signature.b64. Record source run ID and input
and output SHA-256 in distribution/hyperos.json. Update the publication job's
baseline and naming for the next release. Push before inputs expire (3 days).
The publication job verifies the APK and checks upgrade on an Android 16 emulator.

H3.3 restores 500 ms BLE batching. If no device is visible, check the scanner status and use the dedicated BLE restart button. This is separate from retrying L2CAP.

H3.3 polls for a player response every 350 ms up to six times. Delayed BLE reports no longer erase confirmed pause state. A disconnected route cancels pending playback. Test Play and Pause separately before the automatic wear cycle.

H3.4 requests a flush every 750 ms while automation is enabled. Delivery depends on the Bluetooth stack. The panel shows total batch size and timing for the newest observation per selected device. Wear changes older than three seconds are skipped. Test two removal and return cycles on the phone.

H3.5 can follow a probable address change during automation on the same audio route. Two observations, similar RSSI and battery estimates, and a 6–45 second silence are required. This is unverified and can select another nearby pair. Check the switch counter and trace.

H3.6 adds an immediate BLE listener during automation alongside the existing batch scan. Direct and batch observations share the timestamp guard. The panel identifies the latest delivery path. Play confirmation rearms the wear gate without cancelling a pending removal. Check several consecutive cycles on the phone.

H3.7 follows dense BLE reports using elapsed observation windows. After 45 s it requires three observations over at least one second and stronger RSSI on the same audio route. Matching remains approximate. Late recovery clears old pause ownership. Wear history shows the ears still worn and hexadecimal flags. * indicates intermediate observations, ! indicates stale reports.

H3.8 adds optional manual linking of two simultaneously visible broadcasts of the same model. Only link known signals. A removal stays active until the same source reports both worn. Links expire on route change or loss of the second stream. A timed partial wake lock renews during automation on the selected audio route. This increases power use. The screen-off counter counts selected reports while Android is non-interactive. Batch flush requests run every 350 ms, handoff is eligible after 2.2 seconds.
