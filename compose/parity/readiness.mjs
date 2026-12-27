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
  const seen=new Set(shots.filter(s=>!s.warnings.length).map(s=>[s.key,s.width,s.client].join('/')))
  const complete=scene=>[390,834,1440].every(w=>[0,1].every(c=>seen.has([scene,w,c].join('/'))))
  return stages.map(([title,keys,exit])=>{
    const rows=scenarios.filter(([id])=>keys.split(' ').includes(id.split('.')[0]))
    const pending=rows.filter(row=>row[2]!=='++++')
    return {title,exit,keys,total:rows.length,open:pending.length,p1:pending.filter(row=>row[1]===1).length,
      gaps:rows.filter(row=>!row[5]||!row[5].split(' ').every(complete)).map(row=>row[0])}
  })
}
