// Release order is independent of evidence. A screenshot does not approve any axis.
export const stages=[
  ['Вход и сохранность данных','shell account sync','Проверить переходы по ссылке, два аккаунта, отзыв прав, сбой сети во время записи и повтор без дубликатов.'],
  ['Создание и развитие','heroes wizard redcreate','Проверить создание, смену источника, отмену, перезапуск, предпросмотр, сохранение и открытие результата по каждой ветви.'],
  ['Лист и броски','sheet dice systems','Сверить итоговые значения, действия и историю событий. Сохранить утверждённый новый дизайн. Проверить возврат и крупный шрифт.'],
  ['Справочники и правила','books rules','Проверить поиск, фильтры, редактор, доступ к личным записям, обновление версии и открытие без сети.'],
  ['Стол мастера','party story encounter','Сверить действия мастера и игрока в двух клиентах, права, переподключение, порядок событий и экран игроков.'],
  ['Карты, медиа и управление','maps music admin','Проверить большую сцену, сохранение карты, восстановление звука и запрет административных операций игроку.'],
]

export function readiness(areas,scenarios,shots) {
  const groups=stages.flatMap(([,keys])=>keys.split(' '))
  if (new Set(groups).size!==groups.length || groups.slice().sort().join()!==Object.keys(areas).sort().join())
    throw Error('Each release area must have one owner')
  const indexed=new Map(shots.map(s=>[[s.key,s.width,s.client].join('/'),s]))
  function coverage([,,,,,scenes]){
    if(!scenes)return {state:'unassigned',missing:[],warnings:[]}
    const missing=[],warnings=[]
    let found=0
    for(const key of scenes.split(' '))for(const width of [390,834,1440]){
      const pair=[0,1].map(client=>indexed.get([key,width,client].join('/')))
      const label=key+' · '+width
      if(pair.some(Boolean))found++
      if(!pair.every(Boolean))missing.push(label)
      if(pair.some(s=>s?.warnings.length))warnings.push(label)
    }
    const state=warnings.length?'flagged':!found?'absent':missing.length?'partial':'complete'
    return {state,missing,warnings}
  }
  return stages.map(([title,keys,exit])=>{
    const rows=scenarios.filter(([id])=>keys.split(' ').includes(id.split('.')[0]))
    const pending=rows.filter(row=>row[2]!=='++++')
    const visual=Object.fromEntries(rows.map(row=>[row[0],coverage(row)]))
    return {title,exit,keys,visual,total:rows.length,open:pending.length,p1:pending.filter(row=>row[1]===1).length,
      gaps:rows.filter(row=>visual[row[0]].state!=='complete').map(row=>row[0])}
  })
}
