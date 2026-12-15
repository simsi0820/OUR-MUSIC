# OUR MUSIC — Laya Kotlin foundation

This experimental, independent Android project selectively ports GPL-3.0 Laya v1.9.8 components. It is not the full Laya application and is not an official Laya distribution.

Upstream: https://github.com/impin2rex/Laya/tree/eedc3a4b5dfcd365245e47fc6ce5763c2bd9c714

Imported components:
- sharedUi/src/commonMain/kotlin/com/music/laya/ui/components/SearchField.kt (Android resource/keyboard adapter changes)
- shared/src/commonMain/kotlin/com/music/laya/data/SongOrdering.kt (original sorting/filtering code, compatible lightweight Song model)

Existing OUR MUSIC magnetic liquid-glass code remains in the original main branch at a5a247956727fdb5e8bdd8b4bbf379e7c38121cf. The Kotlin AndroidView bridge now ports the spring, drag lens, gradient rim and magnetic icon transforms from the original. V2.4 moves navigation above a separate Compose content host and renders live backdrop refraction using Android 13+ RuntimeShader and RenderNode. Older devices use a clipped magnification fallback. This is a new implementation of the optical stage; the original glass shell is not copied verbatim.

Only user-selected audio files are playable in this foundation. No unofficial streaming endpoints, download extractors, or third-party account cookies are included. This revision adds a new Media3 media session service, full local player, embedded artwork, seeking, favorites, shuffle/repeat, volume/speed and queue. These are independent implementations, not the original Laya player. Licensed online catalogue, full Laya screens, and original DAC transport remain unimplemented. The separate package com.ourmusic.foundation protects the installed legacy app and its data.

V2.5 adds an adaptive two/three-pane tablet interface, usable empty states, and the optional official Jamendo catalog (user-supplied Client ID, noncommercial use, attribution links). Local files and licensed Jamendo streams only. This is still not a complete Laya port. GPU refraction remains untested on a physical device.
