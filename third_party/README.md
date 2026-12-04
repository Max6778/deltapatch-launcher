# Bundled archive reader dependencies

The launcher build downloads these pinned Java libraries into `build/lib/` and packages them in the injected DEX. Their jars are build artifacts and are not committed to this repository.

| Library | Version | License | Purpose |
| --- | --- | --- | --- |
| Junrar | 8.1.2 | UnRAR license | Read RAR archives (RAR formats through RAR 7) |
| SLF4J API | 2.0.17 | MIT | Junrar logging API |
| Apache Commons Compress | 1.28.0 | Apache-2.0 | Read 7z archives |
| Apache Commons IO | 2.20.0 | Apache-2.0 | Commons Compress runtime dependency |
| Apache Commons Codec | 1.19.0 | Apache-2.0 | Commons Compress runtime dependency |
| Apache Commons Lang | 3.18.0 | Apache-2.0 | Commons Compress runtime dependency |

Junrar's UnRAR license permits using the library to read and extract RAR files. It does not permit using the code to create a RAR-compatible archiver or to recreate the proprietary RAR compressor. This launcher only reads mod archives. Keep the complete license text from the matching upstream release with any redistributed dependency bundle.

The three Commons libraries are Apache License 2.0 projects; include the upstream `LICENSE` and `NOTICE` files for each when redistributing the dependency jars outside the APK. SLF4J is MIT licensed; include its upstream license notice. Junrar and SLF4J sources: [Junrar](https://github.com/junrar/junrar), [SLF4J](https://www.slf4j.org/license.html). Apache sources: [Commons Compress](https://commons.apache.org/proper/commons-compress/), [Commons IO](https://commons.apache.org/proper/commons-io/), [Commons Codec](https://commons.apache.org/proper/commons-codec/), [Commons Lang](https://commons.apache.org/proper/commons-lang/).

The build recompiles the Commons Codec 1.19.0 sources with `javac -parameters` and overlays the class files into its pinned jar before D8. The Android 34 D8 used by this workflow crashes on enum classes whose synthetic constructor parameter names are absent; rebuilding with parameter metadata avoids that compiler failure. The original Commons Codec license remains unchanged.

## Format limits

- ZIP and RAR work on Android API 21 and newer.
- 7z needs Android API 26 (Android 8.0) or newer. The 7z reader is isolated in `SevenZipReader` so older Android versions can continue using ZIP and RAR.
- RAR dictionary decoding has a 128 MiB limit; larger RAR dictionaries may not work. 7z decoding has a 128 MiB LZMA/LZMA2 memory cap and does not enable Commons Compress broken-archive recovery. Extracted mod entries are limited to 512 MiB each.
- The importer reads a single archive file. Password protected, multipart, malformed, or unsupported compression archives cannot be installed. It never extracts archive paths directly to disk.
