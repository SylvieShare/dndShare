import assert from 'node:assert/strict'
import {join} from 'node:path'
import {writeFileSync,mkdirSync} from 'node:fs'
import {printedSheet,portraitSmoke} from './sheet-smoke.mjs'

export function printFixture(data){
  const healing=data.items.find(row=>row.id===53)
  healing.data={...healing.data,lvl:0,heal:{add_mod:true,dices:[{count:1,dice_id:'d8'}]}}
  data.spark.data.damage={...data.spark.data.damage,save_ability:'dex',save_effect:'half',save_dc:16}
  const book=data.hero.data.values.spells
  book.grants=[{id:96,key:'gift-spark',tab_key:'bard',source:{label:'Знак луны'},casting_ability:4,cast_level:2}]
  book.slot_pools.short_rest=[{level:2,total:2,used:0}]
}

export async function printLayout(page,url,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const directory=join(output,'print-layout')
  mkdirSync(directory,{recursive:true})
  const reader=await page.context().newPage()
  const network=[]
  await reader.route('**/*',r=>{network.push(r.request().url());return r.abort()})
  try{
    for(const source of ['hero','runner','night','long']){
      const key='paper-'+source
      const original=await (await page.request.get(url+'api/char/'+(source==='long'?'hero':source))).json()
      const values=original.data.values
      if(source==='hero')values.weapon=[{
        uid:'axe',override:{name:'Боевой топор',attacks:[{count:1,dice_id:'d8'}],
          universe_attacks:[{count:1,dice_id:'d10'}],range_min:20,range_max:60},
        desc:'<p>Гравировка <em>на лезвии</em></p>',
      }]
      if(source==='long'){
        values.weapon=Array.from({length:36},(_,index)=>({uid:'weapon-'+index,override:{name:'BOW'+String(index).padStart(3,'0')+' · Арбалет'}}))
        values.person_backstory='<p>Обещание <strong>вернуться домой</strong></p><ol><li>Первый путь</li><li>Второй путь</li></ol>'
        values.notes='<table><thead><tr><th>Запись</th><th>Что известно</th></tr></thead><tbody>'+
          Array.from({length:110},(_,i)=>'<tr><td>ROW'+String(i).padStart(3,'0')+'</td><td>Мельница у реки. Два пути в город.</td></tr>').join('')+
          '</tbody></table><p>ENDNOTES</p>'
        values.items.sections[0].items.push(...Array.from({length:70},(_,i)=>({
          uid:'gear-'+i,override:{name:'GEAR'+String(i).padStart(3,'0')+' · Комплект путешественника'},params:{},count:2})))
      }
      if(source==='night')values.notes='<p><em>Вечерние вести</em></p><p>Только для чтения &amp; печати</p>'
      await page.route(url+'api/char/'+key,r=>r.fulfill({json:{...original,uuid:key}}))
      const html=await printedSheet(page,url,key)
      writeFileSync(join(directory,source+'.html'),html)
      await reader.setContent(html)
      await reader.emulateMedia({media:'print'})
      if(source==='hero'){
        const text=await reader.locator('body').innerText()
        for(const expected of ['Харизма · СЛ 14 · Атака +6','Атака заклинанием +6',
          'Атака заклинанием +3','СЛ 16 · половина урона','Урон · 1d6','Лечение · 1d8 + 4',
          'Знак луны · Интеллект · Круг 2','●○○○','Короткий отдых','1d8','1d10','двумя руками','20/60 фт.','Гравировка'])assert.ok(text.includes(expected),expected)
      }
      if(source==='long'){
        assert.equal(await reader.locator('thead').count(),1)
        assert.equal(await reader.locator('tbody > tr').count(),110)
        assert.equal(await reader.locator('ol > li').count(),2)
        assert.equal(await reader.locator('strong').filter({hasText:'вернуться домой'}).count(),1)
      }
      if(source==='night')assert.equal(await reader.locator('em').innerText(),'Вечерние вести')
      assert.equal(await reader.locator('script,iframe,object,embed,[onclick],[onload],a[href]').count(),0)
      const pdf=await reader.pdf({format:'A4',preferCSSPageSize:true,printBackground:true})
      writeFileSync(join(directory,source+'.pdf'),pdf)
      assert.equal(pdf.subarray(0,5).toString(),'%PDF-')
      console.log(source,pdf.length)
    }
    assert.deepEqual(network,[])
    await portraitSmoke(page,url)
  }finally{await reader.close()}
}
