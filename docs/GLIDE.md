# MoonMap Glide (experimental)
Based on custom-input; separate install ID com.limelight.remoteinput.glide (Android 7+).
Run `bash scripts/setup-glide.sh` before `./gradlew assembleNonRootRelease`.
The engine is FUTO Swipe (GPL-3.0): https://gitlab.futo.org/keyboard/swipe-library
Model weights: https://huggingface.co/futo-org/futo-swipe (FUTO Model Weights License 1.0; visible attribution in settings and candidate bar).
English frequency list: https://github.com/first20hours/google-10000-english (license bundled by setup).
The prebuilt AAR is pinned; check its ABI/API against the public Kotlin interface before release.
Settings > Keyboard Settings > Glide typing: disabled by default. English-only; glide supersedes WASD drag on letters when no modifiers are down. Drag arrows unchanged. Auto commit on by default; auto space off. Four candidates. User dictionary accepts one word per line or pattern TAB output TAB integer weight. Both built-in lists can be disabled independently.
The remote PC does not expose composition/caret state. Correction sends Backspace once per character of the previously inserted string, then UTF-8 text. The correction window is invalidated by other local touches or keyboard events, but external host edits/IDE transformations cannot be observed. Disable Auto commit for safety.
Initial recognition runs synchronously; native/Android build and recognition latency are not verified yet. Test FUTO asset extraction, JNI ABI, candidate handling, switching templates, keyboard resizing, tap/drag gestures and remote backspace replacement before publishing.

Keyboard layout: six rows, with a persistent shifted-number symbol row (! through +). Only active glide candidates replace this row with an opaque background; idle symbols use the normal Key 1 appearance. The floating keyboard is closed via the existing external keyboard toggle. The arrow keys are 1.5 units wide (previously 1), with Up directly above Down and next to slash. Corner move/resize handles remain.

Esc and Backspace now span both the symbol and number rows. The symbol strip and opaque candidate panel occupy only the 12 number/punctuation columns between these keys; their hit regions never cover Esc or Backspace. The small upper-left move grip still taps as Esc.

Live suggestions (enabled by default): partial path snapshots are decoded off the UI thread at most once per 110 ms, one job in flight; preview results never send text, and stale results are discarded. Full-path recognition is serialized on finger-up to maintain input ordering. The setting is under Keyboard Settings. The bottom-right arrow now sends ordinary key-down/up and supports held highlighting and arrow drag; resize is enabled by first holding the upper-left grip, then touching the right arrow. The lower grip is only drawn during that interaction.
