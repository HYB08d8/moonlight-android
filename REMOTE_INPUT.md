# MoonMap — maintenance notes

This fork adds an Android-side remote-input overlay to Moonlight. Keep the upstream branch unchanged; custom changes are on `custom-input`. The host does not need a custom Sunshine build for these inputs.

## Integration points

- `app/src/main/java/com/limelight/RemoteInputOverlay.java`: overlay views, touch routing, keyboard, joystick, editor, anchor geometry, template serialization and migrations. UI and input state are handled on the Android UI thread.
- `app/src/main/java/com/limelight/Game.java`: creates the overlay, intercepts volume keys and edit gestures, forwards overlay key/mouse/axis input to the existing connection, and releases held input on lifecycle transitions.
- `app/src/main/java/com/limelight/binding/input/ControllerHandler.java`: merges custom Xbox button/trigger/stick state with existing controller state on controller 0. Preserve upstream controller arrival and mask behavior when rebasing.
- `app/src/main/assets/remote_templates/default-desktop.json` and `default-xbox.json`: editable bundled layouts. Preserve IDs so template-switch buttons continue to resolve.
- `app/build.gradle` and `.github/workflows/ci.yml`: custom application identity and CI signing/build configuration. Keep the application ID and signing certificate stable for in-place upgrades.

## Input and layout compatibility

Overlay action codes are internal, not Android key codes: mouse buttons -11 through -15; continuous movement/scroll -21 through -28; Xbox buttons -101 through -115, triggers -116/-117, and stick directions -121 through -128. Keep the Xbox action ordering in the overlay and Game flag table synchronized. Stick values are combined and normalized before conversion to signed 16-bit values. Digital buttons and analog sticks do not require the continuous mouse-motion ticker.

The overlay is attached as sibling views of the stream view to preserve split multitouch. Avoid introducing a full-screen touch-consuming container. Preserve input release behavior on overlay changes, cancellation, focus loss and disconnect. The preview layer is visual only.

Templates use JSON format `MoonlightRemoteTemplate`, version 1, and an ID distinct from the display name. They snapshot the overlay's `RemoteInput` preferences, not unrelated Moonlight preferences. Existing preference prefixes and action strings are part of the compatibility contract. Anchor positions and dimensions use dp; the older normalized positions and pixel sizes are retained for migration. The old keyboard alpha keys provide fallback values; the new preview preference is `kb13_show_preview` (default true). Retain the one-time Edit geometry and Xbox D-pad migrations for updates from earlier builds. Do not rewrite existing custom templates when changing bundled defaults.

## Updating from upstream

1. Compare upstream changes to Game, ControllerHandler, Gradle and the CI configuration before merging. Keep the custom overlay and bundled assets intact.
2. Recheck the connection API, controller flags/masks, touch dispatch and lifecycle release hooks. Avoid broad upstream refactors until these integration points are verified.
3. Build `./gradlew assembleNonRootRelease` using the SDK/JDK/NDK versions required by the project. CI signs with the configured permanent key and verifies the certificate, application ID, label and non-debuggable status; never commit signing credentials.
4. Verify both clean install and in-place update, and export templates before testing migrations.

## Manual release checklist

- Open a stream; test volume mouse and simultaneous screen drag, then release and reconnect.
- Test keyboard modifiers in both toggle and hold modes; Korean/English switch; WASD and arrow drag; character preview on/off and WASD suppression.
- Test both Xbox sticks simultaneously, L3/R3, triggers, D-pad diagonals and zero/release behavior.
- Switch Desktop/Xbox via buttons without notifications; duplicate, rename, delete, copy and paste a template; verify anchors on a second aspect ratio.
- Check the APK install over the previous build, verify signature continuity, and retain upstream license notices when sharing.

The CI build validates compilation and signing, not real-device streaming or touch behavior. Manual testing remains necessary before release.
