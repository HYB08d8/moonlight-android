# MoonMap Glide typing

MoonMap v1.1.0 integrates optional Glide typing into the regular MoonMap app
(`com.limelight.remoteinput`, Android 7+). It is not a separate APK.
Glide and two-row numbers/symbols are off by default; direct text input is also
off by default. Existing MoonMap installations retain their package ID and
signing certificate.

Run `bash scripts/setup-glide.sh` before `./gradlew assembleNonRootRelease`.
The engine is [FUTO Swipe](https://gitlab.futo.org/keyboard/swipe-library)
(GPL-3.0), with the [pinned AAR](https://gitlab.futo.org/keyboard/android-libs/-/tree/be4362cf82022e613cd34ff95d579c8502eaad8e).
Model weights: [FUTO Swipe](https://huggingface.co/futo-org/futo-swipe)
(FUTO Model Weights License 1.0; attribution shown in Keyboard Settings).
English frequency list: https://github.com/first20hours/google-10000-english
(license bundled by setup). Model and list licenses are included in APK assets.

Settings > Keyboard Settings > Glide typing: English-only; glide supersedes WASD
drag on unmodified letters. Arrow drag is unchanged. Auto commit is on by
default; auto space is off. Four candidates. User dictionary accepts one word
per line or pattern TAB output TAB integer weight. Both built-in lists can be
disabled independently.

The optional shifted-number symbol row is independent of Glide. The candidate
strip uses only the 12 number/punctuation columns between Esc and Backspace.
When both options are off, the keyboard uses five rows. Esc and Backspace span
both rows when expanded. Arrow keys remain wide; the right arrow is a normal
held key unless the upper-left resize grip is held first.

Live suggestions: partial path snapshots are decoded off the UI thread at most
once per 110 ms, one job in flight; preview results never send text. Full-path
recognition is serialized on finger-up.

Direct text optionally sends Unicode text, including locally composed Hangul.
Ctrl/Alt/Win shortcuts retain physical key events. The PC does not expose its
caret or editing state; correction uses backspaces plus replacement text.
External host edits and application-specific input behavior cannot be detected.
Device/host compatibility and recognition latency require real-device testing.
