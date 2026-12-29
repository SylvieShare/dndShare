package store

import (
	"encoding/json"
	"testing"
)

func TestRedImpactArmorReceipt(t *testing.T) {
	for _, tc := range []struct {
		name                                 string
		hp, sp, raw                          int
		opts                                 RedDamageOptions
		wantHP, wantSP, protection, absorbed int
		injury                               bool
	}{
		{"acid", 30, 11, 0, RedDamageOptions{AblationOnly: true}, 30, 10, 11, 0, false},
		{"blocked", 30, 11, 10, RedDamageOptions{}, 30, 11, 11, 10, false},
		{"threshold at full NPC SP", 30, 11, 10, RedDamageOptions{ArmorMode: "half", IgnoreSPBelow: 11}, 26, 10, 6, 6, false},
		{"below threshold", 30, 10, 10, RedDamageOptions{ArmorMode: "half", IgnoreSPBelow: 11}, 20, 9, 0, 0, false},
		{"nonlethal", 4, 7, 30, RedDamageOptions{Nonlethal: true, Critical: true}, 1, 7, 7, 7, false},
		{"head", 30, 5, 12, RedDamageOptions{Location: "head", Critical: true}, 11, 4, 5, 5, true},
		{"ignore", 30, 11, 14, RedDamageOptions{ArmorMode: "ignore"}, 16, 11, 0, 0, false},
		{"mortal", 0, 0, 1, RedDamageOptions{}, 0, 0, 0, 0, true},
	} {
		t.Run(tc.name, func(t *testing.T) {
			zone := tc.opts.Location
			if zone == "" {
				zone = "body"
			}
			armor := map[string]any{zone: tc.sp}
			v := map[string]any{"health": map[string]any{"current": tc.hp}, "stats": map[string]any{"BODY": 6, "WILL": 6}, "npcArmor": armor, "npcHPMax": 40}
			result, err := applyRedImpact(t.Context(), nil, transferDocument{"values": v}, 0, []ImpactDamage{{Amount: tc.raw}}, &tc.opts)
			if err != nil {
				t.Fatal(err)
			}
			want := RedImpactResult{Location: zone, BeforeSP: tc.sp, AfterSP: tc.wantSP, Protection: tc.protection, CriticalInjury: tc.injury, Nonlethal: tc.opts.Nonlethal}
			if result.Red == nil || *result.Red != want || result.After.Current != tc.wantHP || result.Absorbed != tc.absorbed || number(armor[zone]) != tc.wantSP || result.HPLost != tc.hp-tc.wantHP {
				t.Fatalf("got %+v detail=%+v want %+v", result, result.Red, want)
			}
		})
	}
}

func TestRedAcidImpactFromStoredZeroRoll(t *testing.T) {
	data := map[string]any{"damageRoll": true, "result": map[string]any{"total": 0}}
	parts, err := impactDamageParts(t.Context(), nil, data, 0)
	if err != nil || len(parts) != 1 || parts[0].Amount != 0 {
		t.Fatal(parts, err)
	}
	var doc transferDocument
	if err = json.Unmarshal([]byte(`{"values":{"health":{"current":19,"stabilized":true},"stats":{"BODY":6,"WILL":6},"roles":[{"key":"solo","choices":{"damageDeflection":3}}],"cyberware":{"installations":[{"key":"cyberware-skin-weave"}]}}}`), &doc); err != nil {
		t.Fatal(err)
	}
	hit, err := applyRedImpact(t.Context(), nil, doc, 0, parts, &RedDamageOptions{AblationOnly: true})
	if err != nil || hit.Red.BeforeSP != 7 || hit.Red.AfterSP != 6 || hit.Red.Deflected != 0 || hit.HPLost != 0 || object(doc.values()["health"])["stabilized"] != true {
		t.Fatal(hit, err)
	}
	next, err := applyRedImpact(t.Context(), nil, doc, 0, []ImpactDamage{{Amount: 12}}, nil)
	if err != nil || next.Red.BeforeSP != 6 || next.Red.Deflected != 3 || next.HPLost != 3 || next.Red.AfterSP != 5 {
		t.Fatal(next, err)
	}
}
