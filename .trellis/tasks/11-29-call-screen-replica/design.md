# Design

ReferenceCallStage owns shared layout and controls. VoiceScreen retains subtitle and exit behavior. BailianCall publishes RMS inputLevel at 60ms intervals; zero on mute/end. Generated transparent icons live in drawable-nodpi. Existing camera/share callbacks are reused. No protocol/storage changes.

Revision: CallCaptions derives role-aware transcript entries and companion-only camera text. ReferenceCallStage measures wrapping at available width to retain the latest two lines; camera caption visibility is independent of the non-camera transcript preference. VoiceScreen renders plain gray/black full transcript and passes the existing interrupt callback. Changes are confined to call presentation, pure selection helpers/tests, and design records.
