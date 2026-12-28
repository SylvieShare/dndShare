// Migration-only oracle. The standalone client and its tests only read the frozen answers.
import {readFileSync} from 'node:fs'
import {join} from 'node:path'

export async function ruleSearchCases(handbook){
  const read=name=>readFileSync(join(handbook,'lib',name+'.js'),'utf8')
  const moduleUrl=js=>'data:text/javascript;base64,'+Buffer.from(js).toString('base64')
  const source=read('playerRules').replace("'./playerRuleArticles'","'"+moduleUrl(read('playerRuleArticles'))+"'")
  const {PLAYER_RULE_ARTICLES,searchPlayerRuleEntries}=await import(moduleUrl(source))
  const queries=new Set(['','Концентрация','  ЁЖ  ','  ход   действие ','магия','как','атака','урон','title','section','нетсовпадений'])
  for(const article of PLAYER_RULE_ARTICLES){
    for(const text of [article.title,article.shortTitle,...article.questions,...article.keywords,
      ...article.sections.map(s=>s.title)])queries.add(text)
  }
  return Object.fromEntries([...queries].map(q=>[q,searchPlayerRuleEntries(q).map(({article,section})=>
    article.slug+(section?'#'+section.id:''))]))
}
