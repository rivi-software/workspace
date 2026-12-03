package software.rivi.workspace.features.drive

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.kit.api.ApiError

class DriveUploadSenderTest {
    private class Bytes(override val name: String, private val data: ByteArray) : DriveUploadSource {
        override val contentType: String = "image/jpeg"
        override val size: Long = data.size.toLong()
        var opened = 0

        override fun open(): InputStream {
            opened += 1
            return ByteArrayInputStream(data)
        }
    }

    private val node = """{"ok":true,"node":${DriveSamples.row("dn_9", "photo.jpg")}}"""

    @Test fun sendsASmallFileInOneRequest() =
        runTest {
            val transport = StubTransport { StubTransport.Answer(body = node) }
            val source = Bytes("photo.jpg", ByteArray(10) { it.toByte() })
            val progress = mutableListOf<Float>()
            val row = DriveUploadSender.send(source, "dn_1", DriveSamples.client(transport), singleLimit = 10) { progress += it }
            val request = transport.requests.single()
            assertEquals("PUT", request.method)
            assertEquals("folder=dn_1&name=photo.jpg", request.url.rawQuery)
            assertEquals("image/jpeg", request.header("Content-Type"))
            assertArrayEquals(ByteArray(10) { it.toByte() }, request.body)
            assertEquals("dn_9", row.id)
            assertEquals(listOf(1f), progress)
        }

    @Test fun sendsALargeFileInThePartsTheServerAsksFor() =
        runTest {
            val transport =
                StubTransport { request ->
                    val body = request.body?.decodeToString().orEmpty()
                    when {
                        request.method == "POST" && "\"start\"" in body ->
                            StubTransport.Answer(body = """{"ok":true,"id":"dn_9","uploadId":"up","partSize":4}""")
                        request.method == "PUT" -> {
                            val part = request.url.rawQuery.substringAfter("part=")
                            StubTransport.Answer(body = """{"ok":true,"part":{"partNumber":$part,"etag":"e$part"}}""")
                        }
                        else -> StubTransport.Answer(body = node)
                    }
                }
            val data = ByteArray(10) { it.toByte() }
            val progress = mutableListOf<Float>()
            DriveUploadSender.send(Bytes("video.mov", data), "", DriveSamples.client(transport), singleLimit = 5) { progress += it }
            val calls = transport.requests
            assertTrue(calls.first().body?.decodeToString().orEmpty().contains(""""size":10"""))
            val parts = calls.filter { it.method == "PUT" }
            assertEquals(listOf("id=dn_9&part=1", "id=dn_9&part=2", "id=dn_9&part=3"), parts.map { it.url.rawQuery })
            assertArrayEquals(byteArrayOf(8, 9), parts.last().body)
            assertEquals(listOf(0.4f, 0.8f, 1f), progress)
            val finish = calls.last().body?.decodeToString().orEmpty()
            assertTrue(finish, finish.contains(""""intent":"finish""""))
            assertTrue(finish, finish.contains(""""parts":[{"partNumber":1,"etag":"e1"},{"partNumber":2,"etag":"e2"},{"partNumber":3,"etag":"e3"}]"""))
        }

    @Test fun abortsWhenAPartFails() =
        runTest {
            val transport =
                StubTransport { request ->
                    val body = request.body?.decodeToString().orEmpty()
                    when {
                        "\"start\"" in body -> StubTransport.Answer(body = """{"ok":true,"id":"dn_9","uploadId":"up","partSize":4}""")
                        request.method == "PUT" -> StubTransport.Answer(status = 413, body = """{"ok":false,"error":"Your storage is full."}""")
                        else -> StubTransport.Answer(body = """{"ok":true}""")
                    }
                }
            try {
                DriveUploadSender.send(Bytes("video.mov", ByteArray(10)), "", DriveSamples.client(transport), singleLimit = 5)
                fail("The upload went through")
            } catch (error: ApiError.Server) {
                assertEquals("Your storage is full.", error.message)
            }
            val last = transport.requests.last().body?.decodeToString().orEmpty()
            assertTrue(last, last.contains(""""intent":"abort"""") && last.contains(""""id":"dn_9""""))
        }

    @Test fun readsOnePartAtATime() {
        val input = ByteArrayInputStream(ByteArray(10) { it.toByte() })
        assertEquals(4, DriveUploadSender.readPart(input, 4)?.size)
        assertEquals(4, DriveUploadSender.readPart(input, 4)?.size)
        assertArrayEquals(byteArrayOf(8, 9), DriveUploadSender.readPart(input, 4))
        assertNull(DriveUploadSender.readPart(input, 4))
    }
}
