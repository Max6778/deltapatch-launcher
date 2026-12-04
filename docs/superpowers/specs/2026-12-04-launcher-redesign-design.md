# DeltaPatch launcher redesign

## Intent
Make the Android launcher easier to scan and less frustrating to use, accept ZIP, RAR, and 7z mod packages from file picking and GameBanana, and give mod details and settings their own full-screen pages.

## Goals
- Redesign the launcher around a readable mod library, clear game-file readiness, and an always-visible primary Play action.
- Show each mod’s name, chapter, enabled state, and game-file fit at a glance.
- Open mod details and Settings as pages. Keep dialogs for short decisions, confirmations, and chapter/file selection.
- Read ZIP, RAR, and 7z mod packages through the same scan/install flow; accept only formats the launcher can actually inspect.
- Preserve existing patching, save, log, game-file, music, touch-control, and GameBanana behavior.

## Approaches
1. Retain the current single screen and polish its dialogs. This costs less but leaves details and settings crowded into pop-ups.
2. Redesign the launcher as a focused mod library and add dedicated details/settings pages. This best fits the requested page behavior and keeps navigation shallow. **Selected by the implementer**, based on the user’s instruction to redesign the existing interface.
3. Add a tabbed app shell. This separates tools but adds a navigation layer for a small number of related tasks.

## Design
Use a low-glare dark palette with a restrained cool accent and clear type hierarchy, sized for Android touch use. Take light interaction and layout inspiration from kazwtto/KristalLauncher: Material 3 clarity, strong touch targets, searchable browsing, and readable list or grid patterns. Keep DeltaPatch-specific content and colors; do not copy its assets or add unsupported library features such as favorites or recents. The home screen leads with the game and file readiness, followed by the mod list. Rows keep enable/disable available and provide an obvious route to details. Play and Play original remain anchored at the bottom; secondary actions remain reachable without competing with them. Details show mod metadata, fit status, description, and actions on one scrollable page. Settings presents each current preference and value in a dedicated page. The GameBanana browser keeps its search and result flow; selecting a mod opens a full-page detail view, with file selection and download confirmations as brief dialogs. The reference is for browsing clarity and touch hierarchy, not its implementation stack: stay with plain Java and the existing DEX-injection workflow.

## Archive support
Use Junrar for RAR through version 7 and Apache Commons Compress SevenZFile for 7z. Adapt the existing archive scanner to read only the entries it needs (patches, metadata, icons, and music) and share the current install/validation path. Keep ZIP handling intact. 7z uses random-access file APIs available from Android API 26, so report a clear unsupported-version message on API 21–25 while ZIP and RAR remain available. Cap Junrar dictionary use at 128 MiB and 7z LZMA/LZMA2 use at 128 MiB. Allow 7z compression methods implemented by Commons Compress (Copy, LZMA, LZMA2, BZIP2, and Deflate). Report encrypted/password-required archives, unsupported methods, multipart files, and memory-limit failures as recoverable format limitations. The build workflow must package the reader and required dependencies into the injected DEX.

## Constraints and non-goals
- Stay within the existing Java 8 source and Android API 21 minimum, DEX injection, and Activity navigation architecture.
- Keep existing launcher features and stored preferences.
- Do not rebuild the launcher in a new UI framework or introduce tab navigation.
- Do not add archive creation.

## Builder calls
The implementer chooses exact spacing, colors, reusable view helpers, Activity boundaries, RAR dependency packaging, and honest archive error copy.
