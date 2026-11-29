# Chat screen replica

Approved: five requested visual changes; retain existing avatar, no torch/menu/scenario UI. Screen sharing sends to AI, no local recording.

Acceptance: pink/cyan background without camera, full preview with camera, 字 subtitle toggle, conditional flip button, four image-generated controls and actual microphone-level dots.

Approved subtitle revision: without camera, full conversation is plain left-aligned text over a pink-to-blue background (user gray, companion black), without panel/title/bubbles. With camera, only companion text appears in a translucent white rounded box under the toolbar, latest two wrapped lines. Entering camera enables that box; 字 hides/shows it. No user text in camera captions. Answering uses a gray stop square and clickable interrupt prompt; idle uses actual input-level dots. Preserve transcript follow/history and deduplicate completed draft handoff.

Delivery: build, unit tests, lint, install and launch on RMX5010. User performs on-device acceptance; do not tap through the call UI for testing.
