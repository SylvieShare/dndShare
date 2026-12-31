package web

import (
	"strings"
	"testing"
)

func testComposeSequenceSheet(t *testing.T) {
	sheet := dndReleaseSheet
	document := `{"values":{"name":"Аделина","hp":{"current":21,"max":29},"lvl":{"level":4},
      "spells":{"tabs":[{"key":"bard","name":"Бард","casting_ability":6,"spells":[{"id":802,"key":"spark"}]}],
      "slot_pools":{"long_rest":[{"level":1,"total":4,"used":1},{"level":2,"total":2,"used":0}]}}}}`
	runSeededComposeFixture(t, "sequence-sheet-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(12,'Урон',1) ON CONFLICT DO NOTHING;
        INSERT INTO dndshare.suggest(id,type_id,value,color) VALUES(501,12,'Огонь','#bb5522'),(502,12,'Холод','#55bbff');
        INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(5,'Заклинания',1,'[]');
        INSERT INTO dndshare.item(id,type_id,name,data) VALUES(802,5,'Полярные лучи',
         '{"lvl":1,"range":{"distance":60},"damage":{"range_attack":true,"instances":2,
          "scaling":"slot","addon_instances":1,"dices":[{"count":1,"dice_id":"d6"}],
          "roll_table":{"source":"separate","sides":2,"count":10,
          "rows":[{"value":1,"damage_type":501},{"value":2,"damage_type":502}]}}}');
        INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(802,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data=$1::jsonb WHERE uuid=$2`, document, documentTestCharacter); err != nil {
			t.Fatal(err)
		}
	}, "peer")
}

func testComposeEarlierChoice(t *testing.T) {
	var feed sessionLiveProjection
	var session, author int64
	fixture := runSeededComposeFixture(t, "sequence-long-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(12,'Урон',1) ON CONFLICT DO NOTHING;
        INSERT INTO dndshare.suggest(id,type_id,value,color) VALUES(501,12,'Огонь','#bb5522'),(502,12,'Холод','#55bbff');
        INSERT INTO dndshare.session(uuid,owner_user_id,name,system_id,source_version_id,invite_code)
        SELECT '71000000-0000-4000-8000-000000000001',id,'Маяк',1,1,'LONGX-12345' FROM dndshare.users WHERE login='release-guest';
        INSERT INTO dndshare.session_participant(session_id,user_id,char_id,sort_order)
        SELECT s.id,c.user_id,c.id,row_number() over(order by c.id)
        FROM dndshare.session s CROSS JOIN dndshare."char" c WHERE s.invite_code='LONGX-12345';
        INSERT INTO dndshare.session_event(session_id,author_user_id,actor_char_id,actor_name,event_type,action,data)
        SELECT p.session_id,p.user_id,p.char_id,'Аделина','dice_roll','Давние лучи',
        '{"attackRoll":true,"sequence":{"table":{},"revision":2,"hits":[{"status":"choice",
          "target":{"name":"Секрет мастера"},"choices":[{"id":501,"value":1},{"id":502,"value":2}],
          "result":{"total":4,"parts":[{"kind":"dice","sides":6,"rolls":[4],"sum":4,"n":1,"sign":"+"}]}}]}}'
        FROM dndshare.session_participant p JOIN dndshare.users u ON p.user_id=u.id WHERE u.login='release-owner';
        INSERT INTO dndshare.session_event(session_id,author_user_id,actor_char_id,actor_name,event_type,action,data)
        SELECT p.session_id,p.user_id,p.char_id,'Аделина','dice_roll','Бросок '||n,
        '{"attackRoll":true,"sequence":{"table":{},"finished":true,"revision":3,"hits":[{"status":"miss"}]}}'
        FROM dndshare.session_participant p JOIN dndshare.users u ON p.user_id=u.id CROSS JOIN generate_series(1,205) n
        WHERE u.login='release-owner';`)
		if err != nil {
			t.Fatal(err)
		}
		var other int64
		err = f.pool.QueryRow(t.Context(), `SELECT id,
            (SELECT id FROM dndshare.users WHERE login='release-owner'),
            (SELECT id FROM dndshare.users WHERE login='release-peer')
            FROM dndshare.session WHERE invite_code='LONGX-12345'`).Scan(&session, &author, &other)
		if err != nil {
			t.Fatal(err)
		}
		api := &Server{store: f.store}
		initial, err := feed.chronicle(t.Context(), api, session, author)
		if err != nil || len(initial.Baseline) != 200 || initial.PendingChoices == nil || len(*initial.PendingChoices) != 1 {
			t.Fatalf("expected 200 recent events and one older request: %v", err)
		}
		pending := (*initial.PendingChoices)[0]
		if pending.Action != "Давние лучи" || strings.Contains(string(pending.Data), "Секрет мастера") {
			t.Fatal("wrong author projection for an older event")
		}
		same, err := feed.chronicle(t.Context(), api, session, author)
		if err != nil || same.PendingChoices != nil {
			t.Fatalf("unchanged choices were retransmitted: %v", err)
		}
		hidden, err := f.store.EarlierSpellChoices(t.Context(), session, other, feed.journalCursor)
		if err != nil || len(hidden) != 0 {
			t.Fatalf("second player received another caster's choice: %v", err)
		}
	}, "peer")
	cleared, err := feed.chronicle(t.Context(), &Server{store: fixture.store}, session, author)
	if err != nil || cleared.PendingChoices == nil || len(*cleared.PendingChoices) != 0 {
		t.Fatalf("server did not clear the resolved choice: %v", err)
	}
}
