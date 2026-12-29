package ru.dndshare.preview.characters

private fun safe(text: String) = text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
    .replace("\"","&quot;").replace("'","&#39;")

/** Self-contained printer input. User values are only ever escaped text. */
internal fun printDocument(name:String,sections:List<PrintSection>,front:DndFront?=null):String = buildString {
    append("""<!doctype html><html lang="ru"><head><meta charset="UTF-8">
    <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
    <style>
    @page{size:A4;margin:11mm}
    *{box-sizing:border-box}
    body{font:10pt/1.26 Arial,sans-serif;color:#201d19;margin:0;overflow-wrap:anywhere;orphans:2;widows:2}
    h1,h2{font-family:Georgia,serif;margin:0}
    h1{font-size:23pt;margin-top:1mm}
    h2{font-size:14pt;page-break-after:avoid;margin:2.8mm 0 1mm;padding-bottom:.8mm;border-bottom:1px solid #695a44}
    small,h3{font-size:7.5pt;letter-spacing:.05em;text-transform:uppercase}
    h3{margin:0 0 2mm;text-align:center}
    .front{page-break-after:always;padding:4mm;border:3px double #695a44;min-height:265mm}
    header{padding-bottom:4mm;border-bottom:1px solid #695a44;margin-bottom:3mm}
    .front header{display:grid;grid-template-columns:37% 1fr;gap:6mm;align-items:end}
    .identity,.metrics,.hp{display:grid;gap:2mm;grid-template-columns:repeat(2,minmax(0,1fr))}
    .identity div{border-bottom:1px solid #baaa8d;padding:1mm 0}
    .identity small,.metrics small{display:block;font-size:6.5pt;margin-top:1mm}
    .overview{display:grid;grid-template-columns:36mm minmax(0,1fr) 53mm;gap:2.5mm;align-items:start}
    .overview>div{min-width:0}
    .panel,.stat,.metric{border:3px double #897961;padding:2mm;margin-bottom:2mm;break-inside:avoid}
    .stat,.metric{text-align:center;border-radius:3mm}
    .stat{min-height:22mm}
    .stat b,.metric b,.hp b,.passive b{display:block;font:700 15pt Georgia,serif;margin:1mm auto}
    .metrics{grid-template-columns:repeat(4,minmax(0,1fr));gap:1mm}
    .metric{padding:3mm 1mm;min-height:22mm}
    .hp,.passive{text-align:center}
    .roll{display:flex;gap:1mm;border-bottom:1px dotted #b2a898;padding:1.2mm 0;font-size:8pt;align-items:baseline}
    .roll b{width:7mm;flex:none}
    .line{display:flex;justify-content:space-between;gap:3mm;break-inside:avoid;border-bottom:1px dotted #aaa;
        padding:1.2mm 0;white-space:pre-wrap;min-height:5mm}
    .line b{flex-shrink:0;max-width:60%;text-align:right}
    .portrait{float:left;display:block;width:52mm;height:65mm;object-fit:cover;margin:0 6mm 4mm 0;
        border:1px solid #baaa8d;break-inside:avoid}
    .portrait.red{float:right;width:45mm;height:56.25mm;margin:0 0 4mm 6mm}
    section{display:flow-root}
    h2{clear:both}
    .pairs{columns:2;column-gap:7mm}
    .entry{display:grid;grid-template-columns:32% 1fr;gap:4mm;border-bottom:1px solid #ccc;padding:1.1mm 0;
        white-space:pre-wrap;break-inside:avoid}
    .entry.long{display:block;break-inside:auto}
    .long>b{display:block;break-after:avoid}
    .entry>div{min-width:0}
    .prose p,.prose blockquote,.prose ul,.prose ol{margin:0 0 1.5mm}
    .prose>:last-child{margin-bottom:0}
    .prose blockquote{border-left:2px solid #897961;padding-left:3mm}
    .prose table{table-layout:fixed;width:100%;border-collapse:collapse;white-space:normal;margin:2mm 0}
    .prose thead{display:table-header-group}
    .prose tr{break-inside:avoid}
    .prose th,.prose td{border:1px solid #b2a898;text-align:left;vertical-align:top;padding:1.6mm;white-space:pre-wrap}
    .prose th{background:#eee9df}
    .prose :is(h1,h2,h3,h4,h5,h6){margin:1mm 0;font:700 11pt Georgia,serif;text-align:left;break-after:avoid}
    .line>span,.entry>b{min-width:0}
    .pairs .line{break-inside:avoid}
    .front .line+h3{margin-top:2mm}
    .front .roll{break-inside:avoid}
    @page{@bottom-center{content:counter(page) " / " counter(pages);font:8pt Arial;color:#695a44}}
    </style></head><body>""")
    fun heading() {
        append("<div><small>✦ Лист персонажа ✦</small><h1>").append(safe(name)).append("</h1></div>")
    }
    fun line(key:String,value:String) {
        append("<div class='line'><span>").append(safe(key)).append("</span><b>")
        append(safe(value)).append("</b></div>")
    }
    fun roll(title:String,bonus:String,rank:Int) {
        append("<div class='roll'>").append(proficiencyMark(rank)).append("<b>")
        append(safe(bonus)).append("</b><span>").append(safe(title)).append("</span></div>")
    }
    // Keep the front grid together. Long attack lists continue at full page width.
    val attacks=front?.attacks.orEmpty()
    val primary=attacks.take(5).takeWhile { it.first.length<=64 && it.second.length<=110 }
    if (front!=null) {
        append("<article class='front'><header>")
        heading()
        append("<div class='identity'>")
        for ((key,value) in front.identity) {
            append("<div><b>").append(safe(value.ifBlank { "—" })).append("</b><small>")
            append(safe(key)).append("</small></div>")
        }
        append("</div></header><div class='overview'><div>")
        for (stat in front.stats) {
            append("<div class='stat'><small>").append(safe(stat.title.take(3))).append("</small><b>")
            append(safe(stat.modifier)).append("</b>").append(stat.score).append("</div>")
        }
        append("<div class='panel'><h3>Спасброски</h3>")
        for (stat in front.stats) roll(stat.title,stat.save,if (stat.trained) 1 else 0)
        append("</div></div><div><div class='metrics'>")
        for ((key,value) in front.metrics) {
            append("<div class='metric'><b>").append(safe(value)).append("</b><small>")
            append(safe(key)).append("</small></div>")
        }
        append("</div><div class='panel'><h3>Максимум хитов · ").append(front.maximum).append("</h3>")
        append("<div class='hp'><div><b>").append(front.hp).append("</b><small>Текущие хиты</small></div>")
        append("<div><b>").append(front.temp).append("</b><small>Временные хиты</small></div></div></div>")
        append("<div class='panel'>")
        line("Кости хитов",front.dice)
        append("<h3>Спасброски от смерти</h3>")
        line("Успехи",saveMarks(front.successes))
        line("Провалы",saveMarks(front.failures))
        append("</div><div class='panel'><h3>Атаки</h3>")
        for ((title,details) in primary) line(title,details)
        if (primary.size<attacks.size) line("Атаки далее",(attacks.size-primary.size).toString())
        else repeat(5-primary.size) { line(" "," ") }
        append("</div></div><div><div class='panel passive'><b>").append(front.passive)
        append("</b><small>Пассивное восприятие</small></div><div class='panel'><h3>Навыки</h3>")
        for (skill in front.skills) roll(skill.name,skill.bonus,skill.rank)
        append("</div></div></div></article>")
    } else {
        append("<header>")
        heading()
        append("</header>")
    }
    val remaining=attacks.drop(primary.size)
    val continuation=if(remaining.isEmpty()) emptyList() else listOf(PrintSection("Атаки · продолжение",remaining,true))
    for (section in continuation+sections) {
        append("<section><h2>").append(safe(section.name)).append("</h2>")
        section.portrait?.let { photo ->
            val css=if (photo.layout==PortraitLayout.Red) "portrait red" else "portrait"
            append("<img class='").append(css).append("' alt='Портрет персонажа' src='data:image/png;base64,")
            append(photo.base64).append("'>")
        }
        if (section.compact) append("<div class='pairs'>")
        for ((index,row) in section.values.withIndex()) {
            val (key,value)=row
            val rich=section.formatted[index]
            if (section.compact && rich==null) line(key,value) else {
                val long=value.length>650 || key.length>100 || rich?.source?.contains("<table",true)==true
                append(if(long) "<div class='entry long'>" else "<div class='entry'>")
                append("<b>").append(safe(key)).append("</b>")
                if(rich!=null) append("<div class='prose'>").append(printProse(rich)).append("</div>")
                else append("<span>").append(safe(value)).append("</span>")
                append("</div>")
            }
        }
        if (section.compact) append("</div>")
        append("</section>")
    }
    append("</body></html>")
}
