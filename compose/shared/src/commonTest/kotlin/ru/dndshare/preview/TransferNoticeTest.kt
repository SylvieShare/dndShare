package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.sessions.*

class TransferNoticeTest {
    private val event = Json.parseToJsonElement("""{"id":4,"type":"money_transfer","action":"Передача денег",
        "authorUserId":7,"recipientUserId":8,"sessionOwnerUserId":9,"data":{"senderName":"Лина",
        "recipientName":"Мира","amount":4000000001,"currencyName":"Кроны"}}""").jsonObject

    @Test fun onlyRecipientAndMasterSeeTheCreditAndSenderDoesNotSeeItTwice() {
        for (viewer in listOf(8L,9L)) assertEquals("Лина → Мира · 4000000001 Кроны",moneyNotice(event,viewer))
        for (viewer in listOf(7L,10L)) assertNull(moneyNotice(event,viewer))
        assertNull(moneyNotice(JsonObject(event - "recipientUserId"),8))
        assertNull(moneyNotice(JsonObject(event + ("type" to JsonPrimitive("chat_message"))),8))
    }

    @Test fun transferUsesJournalSourceAndStackSize() {
        val data = Json.parseToJsonElement("""{"source":{"name":"Мел"},"count":3}""").jsonObject
        assertEquals("Мел × 3",transferContent(data))
        assertEquals("Мел",transferContent(JsonObject(data - "count")))
    }

    @Test fun metadataRefreshDoesNotReplayTheNotice() {
        assertTrue(sameNotice(event,JsonObject(event + ("actorImageUrl" to JsonPrimitive("icon")))))
        assertFalse(sameNotice(event,JsonObject(event + ("action" to JsonPrimitive("Обновление")))))
        val changed = JsonObject(event.getValue("data").jsonObject + ("amount" to JsonPrimitive(0)))
        val invalid = JsonObject(event + ("data" to changed))
        assertFalse(sameNotice(event,invalid))
        assertNull(moneyNotice(invalid,8))
    }
}
