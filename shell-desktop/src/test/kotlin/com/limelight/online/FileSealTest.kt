package com.limelight.online

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/** The desktop's token seal: a key file only this user can read, the record unreadable without it. */
class FileSealTest {
    @Test fun aSealedRecordOpensWithItsKeyFileOnlyAndTheFileIsTheUsersAlone() {
        val dir = Files.createTempDirectory("delos-psn-seal").toFile()
        try {
            val keyFile = dir.resolve("psn_tokens.key")
            val plain = "{\"access\":\"a\"}".toByteArray()
            val sealed = FileSeal(keyFile).seal(plain)
            assertFalse(String(sealed, Charsets.ISO_8859_1).contains("access"))
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile.toPath())))
            // Another seal on the same file (the next start) reads it back
            assertArrayEquals(plain, FileSeal(keyFile).open(sealed))
            // A new key (the file lost and made again) cannot open it: the store then counts as signed out
            keyFile.delete()
            assertThrows(Exception::class.java) { FileSeal(keyFile).open(sealed) }
            // A damaged key file is no key
            keyFile.writeBytes(ByteArray(5))
            assertThrows(IllegalStateException::class.java) { FileSeal(keyFile).seal(plain) }
        } finally {
            dir.deleteRecursively()
        }
    }
}
