package ru.dndshare.preview

import ru.dndshare.data.printImageAddress

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.red.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.*

class PrintableTest {
    @Test fun printerCanOnlyReadTheApplicationImageStore() {
        assertEquals("/api/storage/images/17",printImageAddress("https://dndshare.ru/api/storage/images/17"))
        assertEquals("/api/storage/images/1",printImageAddress("/api/storage/images/1"))
        val url="https://storage.yandexcloud.net/dndshare/avatars/portrait.webp"
        assertEquals(url,printImageAddress(url))
        for (invalid in listOf("file:///private", "data:image/svg+xml,<svg/>","/api/user/checkAuth",
            "/api/storage/images/17?other", "/api/storage/images/17/../../chars",
            "https://dndshare.ru.example.org/api/storage/images/1",
            "https://storage.yandexcloud.net/another_user/image.png",
            "https://storage.yandexcloud.net/dndshare/%2e%2E/pic.png"))
            assertNull(printImageAddress(invalid))
    }

    @Test fun checkRasterBeforeDecodingAndPreserveModelMimeChecks() {
        val png=byteArrayOf(-119,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82,0,0,1,0,0,0,1,64,8,6,0,0,0,0)
        assertEquals(256 to 320,rasterSize(png))
        assertEquals(256 to 320,rasterSize(png,"image/png"))
        assertNull(rasterSize(png,"image/webp"))
        assertNull(rasterSize(png.copyOf(20)))
        png[16]=1
        assertNull(rasterSize(png))
        assertNull(rasterSize("<svg><script>window.print()</script></svg>".encodeToByteArray()))
    }

    @Test fun reconstructOnlySupportedFormattingAndNeverPassThroughRawTags() {
        val safe=printProse(PrintProse("Метка <img>", """<p>Черта <strong>героя</strong></p><ol><li>Первый</li><li>Второй</li></ol><table><tr><th>Вещь</th><th>Цена</th></tr><tr><td colspan="2">Руна &amp; свет</td></tr></table>"""))
        assertContains(safe,"Метка &lt;img&gt;")
        assertContains(safe,"<strong>героя</strong>")
        assertContains(safe,"<ol><li>Первый</li><li>Второй</li></ol>")
        assertContains(safe,"<thead><tr><th>Вещь</th><th>Цена</th></tr></thead>")
        assertContains(safe,"""<td colspan="2">Руна &amp; свет</td>""")
        val hostile=printProse(PrintProse("", """<p onclick="x()">Текст<img src="https://invalid"></p><a href="/chars">Список</a><script>alert(1)</script><p>&lt;iframe&gt;</p>"""))
        for(mark in listOf("onclick","<img","href=","<script","<iframe"))assertFalse(mark in hostile)
        assertContains(hostile,"Текст")
        assertContains(hostile,"Список")
    }

    @Test fun longReadOnlyTablesDoNotLiftEditorLimits() {
        val table="<table>" + (1..110).joinToString("") { "<tr><td>$it</td></tr>" } + "</table>"
        assertTrue(richBlocks(table).isEmpty())
        val result=printProse(PrintProse("",table))
        assertEquals(110,Regex("<tr>").findAll(result).count())
        assertContains(result,"<td>110</td>")
    }

    @Test fun neverInterpretUserMarkup() {
        val html = printDocument("<img src='http://outside'>", listOf(
            PrintSection("А & Б", listOf("Имена" to "</td></tr><script>alert('a')</script>"))))
        assertFalse("<img" in html)
        assertFalse("<script" in html)
        assertContains(html, "А &amp; Б")
        assertContains(html, "default-src 'none'")
        assertContains(html, "&lt;script&gt;")
    }
}
