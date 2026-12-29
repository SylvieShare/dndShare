-- Explicit catalogue operation. Preview by default. To apply, run inside a
-- transaction with SET LOCAL dndshare.red_surgery_option = 'apply'.
DO $repair$
DECLARE
    apply_changes boolean := current_setting('dndshare.red_surgery_option',true) IS NOT DISTINCT FROM 'apply';
    type_id_red bigint;
    dictionary_id bigint;
    option_path text[];
    options jsonb;
    option_count integer;
    dictionary_count integer;
    matching_items integer;
    option_label text;
    dictionary_label text;
    title text;
BEGIN
    IF apply_changes THEN
        PERFORM pg_advisory_xact_lock(744349807); -- RED import
        PERFORM pg_advisory_xact_lock(1145980229); -- catalogue writes
        LOCK TABLE dndshare.suggest IN SHARE ROW EXCLUSIVE MODE;
    END IF;
    SELECT t.id,d.id INTO STRICT type_id_red,dictionary_id
    FROM dndshare.source s
    JOIN dndshare.item_type t ON t.source_id=s.id AND t.name='Киберимпланты'
    JOIN dndshare.suggest_type d ON d.source_id=s.id AND d.name='Места установки'
    WHERE s.name='Cyberpunk' AND EXISTS (
        SELECT 1 FROM dndshare.source_version v WHERE v.source_id=s.id AND v.version='RED'
    );

    SELECT ARRAY[(a.n-1)::text,'fields',(b.n-1)::text,'options'],b.field->'options'
    INTO STRICT option_path,options
    FROM dndshare.item_type t,
        jsonb_array_elements(t.fields) WITH ORDINALITY a(field,n),
        jsonb_array_elements(a.field->'fields') WITH ORDINALITY b(field,n)
    WHERE t.id=type_id_red AND a.field->>'key'='facts' AND a.field->>'type'='object'
      AND b.field->>'key'='surgery' AND b.field->>'type'='select'
      AND jsonb_typeof(b.field->'options')='array';
    SELECT count(*),min(o->>'label') INTO option_count,option_label
    FROM jsonb_array_elements(options) o WHERE o->>'value'='notApplicable';
    SELECT count(*),min(value) INTO dictionary_count,dictionary_label
    FROM dndshare.suggest WHERE type_id=dictionary_id AND user_id IS NULL AND code='notApplicable';
    IF option_count>1 OR dictionary_count>1 THEN
        RAISE EXCEPTION 'Ambiguous RED surgery option';
    END IF;
    title := coalesce(nullif(dictionary_label,''),nullif(option_label,''),'Не требуется');
    SELECT count(*) INTO matching_items FROM dndshare.active_item
    WHERE type_id=type_id_red AND user_id IS NULL AND data#>>'{facts,surgery}'='notApplicable';
    RAISE NOTICE 'RED type=% dictionary=% items=% add_option=% add_word=% apply=%',
        type_id_red,dictionary_id,matching_items,option_count=0,dictionary_count=0,apply_changes;
    IF NOT apply_changes THEN RETURN; END IF;
    IF option_count=0 THEN
        UPDATE dndshare.item_type SET fields=jsonb_set(fields,option_path,
            options || jsonb_build_array(jsonb_build_object('value','notApplicable','label',title)),false)
        WHERE id=type_id_red AND fields#>option_path=options;
        IF NOT FOUND THEN RAISE EXCEPTION 'RED schema changed'; END IF;
    END IF;
    IF dictionary_count=0 THEN
        INSERT INTO dndshare.suggest(type_id,code,value,"desc") VALUES(dictionary_id,'notApplicable',title,'');
    END IF;
END
$repair$;
