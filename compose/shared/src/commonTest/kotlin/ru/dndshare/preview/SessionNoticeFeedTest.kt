package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.data.PartyInbox
import ru.dndshare.preview.sessions.SessionNoticeFeed

class SessionNoticeFeedTest {
    private fun row(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val transfer=row("""{"id":11,"eventId":88,"authorUserId":4,"recipientUserId":7,
        "senderName":"Мирра","itemName":"Мел","status":"pending","entry":{"count":3}}""")
    private val inbox=PartyInbox(offers=listOf(transfer))
    private fun event(data:String,type:String="item_transfer",id:Long=88)=row(
        """{"id":$id,"type":"$type","authorUserId":4,"recipientUserId":7,"sessionOwnerUserId":9,
            "actorName":"Мирра","action":"Событие","data":$data}""")
    private val pending=event("""{"status":"pending","itemName":"Мел","count":3}""")

    @Test fun ownDamageChoiceIsActionableOncePerRevisionAndOnlyOnTheRightSheet() {
        val center=NoticeCenter()
        var opened=0L
        fun feed(id:String)=SessionNoticeFeed("room",7,center,id,onChoice={opened=it}) {}
        fun cast(revision:Int,status:String)=row("""{"id":91,"type":"dice_roll","actorCharUuid":"hero","authorUserId":7,
            "action":"Лучи","data":{"sequence":{"instances":3,"projectile":2,"revision":$revision,
            "hits":[{"status":"$status","choices":[{"id":501},{"id":502}]}]}}}""")
        val item=cast(3,"choice")
        feed("other").accept(listOf(item),null,false)
        assertTrue(center.entries.isEmpty())
        val active=feed("hero")
        active.accept(listOf(item),null,false)
        val notice=center.entries.single()
        assertEquals("Лучи · Снаряд 2 из 3",notice.message)
        notice.open?.invoke()
        assertEquals(91L,opened)
        active.accept(null,null,false)
        active.accept(listOf(item),null,false)
        assertSame(notice,center.entries.single())
        active.accept(listOf(cast(4,"ready")),null,false)
        assertTrue(center.entries.isEmpty())
        feed("hero").accept(listOf(item),null,false)
        assertTrue(center.entries.isEmpty())
        active.accept(listOf(cast(6,"choice")),null,false)
        assertEquals(1,center.entries.size)
        active.accept(emptyList(),null,false)
        assertTrue(center.entries.isEmpty())
        active.accept(listOf(cast(7,"choice")),null,true)
        assertTrue(center.entries.isEmpty())
        assertEquals("/sessions/room?view=events&event=91",appPath("/sessions/room?view=events&event=91"))
        assertEquals("/sessions/room?view=events",appPath("/sessions/room?view=events&event=-1"))
    }

    @Test fun inboxHeadingMatchesAllPendingKinds() {
        val spell=row("""{"purpose":"use","source":"spells"}""")
        val plan=row("""{"purpose":"use","application":{"sourceKind":"spell"}}""")
        val dose=row("""{"purpose":"use","source":"items"}""")
        assertEquals("Передачи предметов",offerHeading(listOf(transfer)))
        assertEquals("Эффекты заклинаний",offerHeading(listOf(spell,plan)))
        assertEquals("Применение предметов",offerHeading(listOf(dose)))
        assertEquals("Запросы на применение",offerHeading(listOf(dose,spell)))
        assertEquals("Передачи и применения",offerHeading(listOf(transfer,dose,plan)))
    }

    @Test fun spellRequestArrivingBeforeTheStreamIsNotAnItem() {
        val center=NoticeCenter()
        val spell=JsonObject(transfer + row("""{"purpose":"use","source":"spells","itemName":"Покров"}"""))
        SessionNoticeFeed("room",7,center,"hero") {}.accept(null,PartyInbox(offers=listOf(spell)),false)
        assertEquals("Эффект заклинания",center.entries.single().title)
        assertTrue("Покров" in center.entries.single().message)
    }

    @Test fun eitherArrivalOrderKeepsOneCardAndResolutionClearsIt() {
        for (streamFirst in listOf(false,true)) {
            val center=NoticeCenter()
            var opened=false
            val feed=SessionNoticeFeed("room",7,center,"hero") { opened=true }
            if (streamFirst) feed.accept(listOf(pending),null,false) else feed.accept(null,inbox,false)
            val card=center.entries.single()
            assertTrue("Мел × 3" in card.message)
            feed.accept(listOf(pending),inbox,false)
            assertSame(card,center.entries.single())
            card.open?.invoke()
            assertTrue(opened)
            feed.accept(listOf(event("""{"status":"accepted"}""")),inbox,false)
            assertTrue(center.entries.isEmpty())
            feed.accept(null,inbox,false)
            assertTrue(center.entries.isEmpty())
        }
    }

    @Test fun accountSessionAndReaderBoundariesSurviveRemount() {
        val center=NoticeCenter()
        val feed=SessionNoticeFeed("first",7,center,"hero") {}
        feed.accept(null,inbox,true)
        SessionNoticeFeed("first",7,center,"hero") {}.accept(null,inbox,false)
        SessionNoticeFeed("second",8,center,"hero") {}.accept(null,inbox,false)
        assertTrue(center.entries.isEmpty())
        val other=SessionNoticeFeed("second",7,center,"hero") {}
        other.accept(null,inbox,false)
        feed.clear()
        assertEquals("session:second:88",center.entries.single().key)
        other.clear()
        assertTrue(center.entries.isEmpty())
    }

    @Test fun onlyMasterSeesForeignRollAndNotOnFirstReadOrAvatarRefresh() {
        val roll=event("""{"result":{"total":17,"parts":[{"kind":"dice","sides":20,"rolls":[17]}]}}""","dice_roll")
        for(user in listOf(4L,7L,9L)) {
            val center=NoticeCenter()
            val feed=SessionNoticeFeed("room",user,center,null) {}
            feed.accept(listOf(roll),null,false)
            assertTrue(center.entries.isEmpty())
            val next=JsonObject(roll+("id" to JsonPrimitive(89)))
            feed.accept(listOf(roll,next),null,false)
            if(user!=9L) { assertTrue(center.entries.isEmpty());continue }
            val notice=center.entries.single()
            assertEquals("17",notice.total)
            assertEquals(1,notice.parts.size)
            feed.accept(listOf(JsonObject(next+("actorImageUrl" to JsonPrimitive("updated")))),null,false)
            assertSame(notice,center.entries.single())
            feed.accept(listOf(next),null,true)
            assertTrue(center.entries.isEmpty())
        }
    }

    @Test fun interactionOpensTheOtherParticipantAndNeverGuessesAnUnrelatedPeer() {
        val center=NoticeCenter()
        var peer:String?=null
        val feed=SessionNoticeFeed("room",7,center,"hero") { peer=it }
        val chat=event("""{"message":"Привет","senderCharUuid":"other","recipientCharUuid":"hero"}""","chat_message")
        feed.accept(emptyList(),PartyInbox(events=listOf(chat)),false)
        val card=center.entries.single()
        assertEquals("Открыть чат",card.action)
        card.open?.invoke()
        assertEquals("other",peer)
        assertNull(ru.dndshare.preview.sessions.interactionPeer(chat.getValue("data").jsonObject,"stranger"))
    }

    @Test fun automaticUseHasAReceiptAndUnreadMessagesAreNotLostInTheBaseline() {
        val center=NoticeCenter()
        val feed=SessionNoticeFeed("room",7,center,"hero") {}
        val chat=event("""{"message":"Привет"}""","chat_message",90)
        feed.accept(listOf(chat),null,false)
        assertTrue(center.entries.isEmpty())
        feed.accept(listOf(chat),PartyInbox(events=listOf(chat)),false)
        assertTrue("Привет" in center.entries.single().message)
        val used=event("""{"purpose":"use","status":"accepted","autoAccepted":true,
            "source":{"name":"Зелье"},"applicationResult":{"healing":{"applied":4}}}""")
        feed.accept(listOf(chat,used),null,false)
        assertEquals(2,center.entries.size)
        assertEquals("Применено · Зелье",center.entries.last().title)
        assertNotNull(center.entries.last().application)
    }
}
