# OUR MUSIC — Laya Kotlin foundation

This experimental, independent Android project selectively ports GPL-3.0 Laya v1.9.8 components. It is not the full Laya application and is not an official Laya distribution.

Upstream: https://github.com/impin2rex/Laya/tree/eedc3a4b5dfcd365245e47fc6ce5763c2bd9c714

Imported components:
- sharedUi/src/commonMain/kotlin/com/music/laya/ui/components/SearchField.kt (Android resource/keyboard adapter changes)
- shared/src/commonMain/kotlin/com/music/laya/data/SongOrdering.kt (original sorting/filtering code, compatible lightweight Song model)

Existing OUR MUSIC magnetic liquid-glass code remains in the original main branch at a5a247956727fdb5e8bdd8b4bbf379e7c38121cf. Its Compose integration is not yet done. This preview has a standard Compose bottom bar, not the original glass engine.

Only user-selected audio files are playable in this foundation. No unofficial streaming endpoints, download extractors, or third-party account cookies are included. Licensed online catalogue, full Laya screens, original DAC transport, background service and glass integration remain unimplemented. The separate package com.ourmusic.foundation protects the installed legacy app and its data.
