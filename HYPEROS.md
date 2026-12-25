# LibrePods for stock HyperOS

The hyperos branch builds a FOSS diagnostic app. The main branch tracks upstream.
Only install LibrePods-HyperOS-H2 from the signed APK workflow. H2-signing-inputs
contains ephemeral Android debug builds that are unsuitable for updates.

## Check a device

Start music, open Troubleshooting and check the newest event at the top.
Retry connection rechecks the A2DP route and cached service UUIDs.
A 10-second watchdog closes a pending control socket. Look for a timeout,
the result of close and whether connect actually returned. If the OS never
unblocks it, overlapping attempts stay disabled to avoid accumulating threads.
Opening the case nearby can show a BLE preview for up to 15 seconds.
This is the latest matching advertisement from any nearby device. It uses
upstream's approximate public-field decoder, which may misread new models.
It never authorizes automatic actions.

## Preserve the signing identity

Keep both private signing files outside Git. Never attach them to an issue,
workflow, pull request, public link or artifact. Back them up separately.
The signer script pins the SHA-256 of the public certificate. Use Android
Build Tools 36 and JDK 21. Point KEY_DIR at the private folder, APKSIGNER_JAR
at lib/apksigner.jar and AAPT2 at aapt2 in the build tools.

1. Review the commit and obtain both input APKs from one trusted build run.
   Check the application ID and increasing version codes. The workflow uses
   200000000 + 2 * run number + offset. Keep its workflow identity or explicitly
   raise the base before resetting the run count. Never reuse an old version.
2. Outside the checkout, sign input-0.apk using bash tools/sign-hyperos.sh
   with the output fixture.apk and the previous official HyperOS signed APK
   as the third argument. Only for the initial baseline use - instead.
   Sign input-1.apk with the same script, output LibrePods-H2.apk and prior
   fixture.apk. Use version-specific release names when making the next release.
3. Use bsdiff from each original input to its signed output. Base64 encode
   the fixture delta into distribution/fixture.b64 and the installable delta
   into distribution/signature.b64. Verify both locally using bspatch and cmp.
   Record the source run ID and SHA-256 values in distribution/hyperos.json.
   Only these public APK deltas go to GitHub. No private key is required in CI.
4. Push the manifest together with both deltas before the input run expires
   (three days). The publish workflow checks hashes and the pinned signer,
   uploads the final APK and tests adb install -r with a private data marker.
   Archive the final APK before the download expires. For the next release
   update H2 labels in the build, distribution workflow and interface.
