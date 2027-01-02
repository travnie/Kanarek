package com.kanarek.files

import kotlin.test.Test
import kotlin.test.assertEquals

class FileTypesTest {
    @Test fun specificMimeBeatsTheExtension() {
        assertEquals(FileType.IMAGE, FileTypes.of("notes.txt", "image/png"))
        assertEquals(FileType.PDF, FileTypes.of("track.mp3", "application/pdf"))
        assertEquals(FileType.AUDIO, FileTypes.of("playlist.m3u", "audio/mpeg"))
    }

    @Test fun genericOrMissingMimeLetsTheExtensionDecide() {
        for (mime in listOf(null, "", "   ", "application/octet-stream", "*/*", "text/plain")) {
            assertEquals(FileType.AUDIO, FileTypes.of("track.mp3", mime), "mime=$mime")
            assertEquals(FileType.ARCHIVE, FileTypes.of("bundle.ZIP", mime), "mime=$mime")
            assertEquals(FileType.VIDEO, FileTypes.of("clip.mkv", mime), "mime=$mime")
        }
    }

    @Test fun textPlainWithUnknownExtensionIsText() {
        assertEquals(FileType.TEXT, FileTypes.of("readme", "text/plain"))
        assertEquals(FileType.TEXT, FileTypes.of(null, "text/plain; charset=utf-8"))
        assertEquals(FileType.OTHER, FileTypes.of("readme", null))
        assertEquals(FileType.OTHER, FileTypes.of("readme", "application/octet-stream"))
        assertEquals(FileType.OTHER, FileTypes.of(null, null))
    }

    @Test fun mimeParametersAndCaseAreIgnored() {
        assertEquals(FileType.IMAGE, FileTypes.of(null, "IMAGE/PNG"))
        assertEquals(FileType.PDF, FileTypes.of(null, "Application/PDF; version=1.7"))
        assertEquals(FileType.TEXT, FileTypes.of("notes.unknownext", "Text/Plain; charset=UTF-8"))
    }

    @Test fun m3uMimeTypesArePlaylistsNotAudio() {
        for (mime in listOf(
            "audio/mpegurl", "audio/x-mpegurl",
            "application/mpegurl", "application/x-mpegurl", "application/vnd.apple.mpegurl",
        )) {
            assertEquals(FileType.PLAYLIST, FileTypes.of(null, mime), "mime=$mime")
        }
        assertEquals(FileType.AUDIO, FileTypes.of(null, "audio/mpeg"))
    }

    @Test fun unrecognizedSpecificMimeFallsBackToTheExtension() {
        assertEquals(FileType.TEXT, FileTypes.of("slides.pptx", "application/vnd.ms-powerpoint"))
        assertEquals(FileType.TEXT, FileTypes.of("letter.doc", "application/msword"))
        assertEquals(FileType.OTHER, FileTypes.of("data.xyz", "application/x-foobar"))
    }

    @Test fun filePreviewHeaderMimesMapSensibly() {
        // MIMEs produced by FilePreviews header detection.
        assertEquals(FileType.PDF, FileTypes.of("doc.bin", "application/pdf"))
        assertEquals(FileType.ARCHIVE, FileTypes.of(null, "application/zip"))
        assertEquals(FileType.ARCHIVE, FileTypes.of(null, "application/gzip"))
        assertEquals(FileType.ARCHIVE, FileTypes.of(null, "application/x-7z-compressed"))
        assertEquals(FileType.ARCHIVE, FileTypes.of(null, "application/vnd.rar"))
        assertEquals(FileType.IMAGE, FileTypes.of(null, "image/webp"))
        assertEquals(FileType.AUDIO, FileTypes.of(null, "audio/flac"))
        assertEquals(FileType.AUDIO, FileTypes.of("voice.ogg", "application/ogg"))
        assertEquals(FileType.VIDEO, FileTypes.of("movie.ogv", "application/ogg"))
        assertEquals(FileType.OTHER, FileTypes.of("db.sqlite", "application/vnd.sqlite3"))
    }

    @Test fun playlistAndOpmlFilesAreDocuments() {
        assertEquals(FileType.PLAYLIST, FileTypes.of("channels.m3u8", null))
        assertEquals(FileType.PLAYLIST, FileTypes.of("channels.M3U", "application/octet-stream"))
        assertEquals(FileType.OPML, FileTypes.of("feeds.opml", null))
        assertEquals(FileType.OPML, FileTypes.of("feeds.opml", "text/x-opml"))
        assertEquals(FileCategory.DOCUMENT, FileType.PLAYLIST.category)
        assertEquals(FileCategory.DOCUMENT, FileType.OPML.category)
    }

    @Test fun xmlMimesLetTheExtensionFindOpml() {
        for (mime in listOf("text/xml", "application/xml", "text/x-opml+xml")) {
            assertEquals(FileType.OPML, FileTypes.of("subscriptions.opml", mime), "mime=$mime")
        }
        assertEquals(FileType.TEXT, FileTypes.of("feed", "application/xml"))
        assertEquals(FileType.TEXT, FileTypes.of("data", "application/json"))
    }

    @Test fun officeDocumentsDetectedAsZipStayDocuments() {
        assertEquals(FileType.TEXT, FileTypes.of("letter.docx", "application/zip"))
        assertEquals(FileType.ARCHIVE, FileTypes.of("bundle.zip", "application/zip"))
    }

    @Test fun officeDocumentsAreText() {
        assertEquals(FileType.TEXT, FileTypes.of("letter.docx", null))
        assertEquals(FileType.TEXT, FileTypes.of("sheet.xlsx", "application/octet-stream"))
        assertEquals(FileType.TEXT, FileTypes.of("deck.odp", null))
    }

    @Test fun weirdNamesAndMimesAreSafe() {
        assertEquals(FileType.OTHER, FileTypes.of("", null))
        assertEquals(FileType.OTHER, FileTypes.of(".gitignore", null)) // hidden file, no extension
        assertEquals(FileType.OTHER, FileTypes.of("noextension", null))
        assertEquals(FileType.OTHER, FileTypes.of("trailing.", null))
        assertEquals(FileType.IMAGE, FileTypes.of("photo.JPEG", null))
        assertEquals(FileType.ARCHIVE, FileTypes.of("backup.tar.gz", null))
        assertEquals(FileType.AUDIO, FileTypes.of("a".repeat(10_000) + ".mp3", null))
        assertEquals(FileType.OTHER, FileTypes.of(null, "application/" + "x".repeat(10_000)))
        assertEquals(FileType.OTHER, FileTypes.of(null, "; charset=utf-8"))
    }
}
