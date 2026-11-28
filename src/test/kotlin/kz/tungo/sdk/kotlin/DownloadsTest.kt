package kz.tungo.sdk.kotlin

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kz.tungo.sdk.kotlin.errors.NotFoundException
import kz.tungo.sdk.kotlin.models.GetCompanyBatchExportFormat
import kz.tungo.sdk.kotlin.models.GetCompanyProposalExportFormat
import okhttp3.mockwebserver.MockResponse
import okio.Buffer

/** Operations that answer with a file: chat files and the proposal and batch exports. */
class DownloadsTest {
    private val bytes = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 0x03, 0x04, 0x00, 0xFF.toByte(), 0xFE.toByte(), 0x80.toByte(), 0x0A, 0x0D)

    private fun file(contentType: String?, vararg headers: Pair<String, String>): MockResponse {
        val response = MockResponse().setResponseCode(200).setBody(Buffer().write(bytes))
        if (contentType != null) response.setHeader("Content-Type", contentType)
        for ((name, value) in headers) response.setHeader(name, value)
        return response
    }

    @Test
    fun anExportReturnsTheExactBytesWithTheNameAndType() = runBlocking<Unit> {
        MockApi().use { api ->
            api.server.enqueue(file(XLSX, "Content-Disposition" to DISPOSITION, "x-request-id" to "req_dl_1"))
            val file = api.client().proposals.export("P-000123", format = GetCompanyProposalExportFormat.PDF)
            assertContentEquals(bytes, file.content)
            assertEquals(bytes.size, file.size)
            assertContentEquals(bytes, file.inputStream().readBytes())
            assertEquals("Отчёт.xlsx", file.filename)
            assertEquals(XLSX, file.contentType)
            assertEquals("req_dl_1", file.requestId)
            assertEquals(200, file.status)
            assertEquals(DISPOSITION, file.headers["content-disposition"])
            assertTrue("size=${bytes.size}" in file.toString() && "Отчёт.xlsx" in file.toString(), file.toString())

            val request = api.take()
            assertEquals("GET", request.method)
            assertEquals("/v1/companies/co_1/proposals/P-000123/export", request.requestUrl!!.encodedPath)
            assertEquals("format=pdf", request.requestUrl!!.encodedQuery)
            assertEquals("*/*", request.getHeader("Accept"))
            assertEquals(MockApi.KEY, request.getHeader("x-api-key"))

            val saved = file.writeTo(Files.createTempFile("tungo-download", ".xlsx"))
            try {
                assertContentEquals(bytes, Files.readAllBytes(saved))
            } finally {
                Files.delete(saved)
            }
        }
    }

    @Test
    fun aChatFileAndABatchExport() = runBlocking<Unit> {
        MockApi().use { api ->
            val client = api.client()
            api.server.enqueue(file("application/octet-stream"))
            val file = client.chat.downloadFile("dlg_1", "report.docx")
            assertContentEquals(bytes, file.content)
            assertNull(file.filename, "no Content-Disposition, no name")
            assertEquals("application/octet-stream", file.contentType)
            assertEquals("/v1/companies/co_1/chat/dlg_1/files/report.docx", api.take().requestUrl!!.encodedPath)

            api.server.enqueue(MockResponse().setResponseCode(200).setHeader("x-request-id", "req_dl_2"))
            val response = client.batches.withRawResponse.export("b_1", format = GetCompanyBatchExportFormat.CSV)
            assertEquals(0, response.body.size)
            assertNull(response.body.contentType)
            assertEquals("req_dl_2", response.requestId)
            val request = api.take()
            assertEquals("/v1/companies/co_1/batch/b_1/export", request.requestUrl!!.encodedPath)
            assertEquals("format=csv", request.requestUrl!!.encodedQuery)
        }
    }

    @Test
    fun aMissingFileIsTheTypedNotFoundError() = runBlocking<Unit> {
        MockApi().use { api ->
            api.enqueueJson(
                """{"type":"error","error":{"type":"not_found_error","message":"Файл не найден"},"request_id":"req_404"}""",
                404,
            )
            val error = assertFailsWith<NotFoundException> { api.client().chat.downloadFile("dlg_1", "gone.xlsx") }
            assertEquals(404, error.status)
            assertEquals("req_404", error.requestId)
            assertEquals(1, api.server.requestCount)
        }
    }

    @Test
    fun aBusyServerIsRetried() = runBlocking<Unit> {
        MockApi().use { api ->
            api.server.enqueue(MockResponse().setResponseCode(503).setBody(Fixtures.error("unavailable_error", "позже")))
            api.server.enqueue(file(XLSX, "Content-Disposition" to DISPOSITION))
            val file = api.client().proposals.export("P-000123")
            assertContentEquals(bytes, file.content)
            assertEquals("Отчёт.xlsx", file.filename)
            assertEquals(2, api.server.requestCount)
            assertEquals(1, api.sleeps.size)
        }
    }

    private companion object {
        const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val DISPOSITION = "attachment; filename=\"Otchet.xlsx\"; filename*=UTF-8''%D0%9E%D1%82%D1%87%D1%91%D1%82.xlsx"
    }
}
