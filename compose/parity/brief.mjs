// Read the registry directly so module ownership and checks have one source.
import {execFileSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {areas,scenarios,evidence,uiRoot,ownerPath} from './registry.mjs'

const root=fileURLToPath(new URL('../../',import.meta.url))
const git=(...args)=>execFileSync('git',args,{cwd:root,encoding:'utf8'}).trimEnd()
const read=name=>readFileSync(new URL('../../'+name,import.meta.url),'utf8').trim()

export function brief(key=''){
  const group=key.split('.')[0]
  const row=scenarios.find(r=>r[0]===key)
  if(key&&!row&&!Object.hasOwn(areas,key))throw Error('Unknown area or scenario: '+key)
  const rows=scenarios.filter(r=>!key||r[0]===key||r[0].startsWith(key+'.'))
  const open=rows.filter(r=>r[2]!=='++++')
  const urgent=open.filter(r=>r[1]===1)
  const [branch,...changes]=git('-c','core.quotePath=false','status','--porcelain','--branch').split(/\r?\n/)
  const lines=[branch+' · '+git('rev-parse','--short','HEAD')+' · deploy/web-client '+read('deploy/web-client'),
    ...changes.slice(0,6)]
  if(changes.length>6)lines.push('Ещё файлов: '+(changes.length-6))
  lines.push('Открыто '+open.length+' из '+rows.length+' · P1 '+urgent.length)
  if(!key){
    const plan=read('plans/compose-migration.md').split(/^## Точка продолжения\s*$/m)[1]
    if(!plan)throw Error('Missing continuation section')
    lines.push(plan.trim().split(/\r?\n\r?\n/)[0].slice(0,600))
    lines.push('Разделы: '+Object.keys(areas).join(' '))
  }else{
    const [title,reference,vue,ui,owner,routes]=areas[group]
    lines.push(title+' · '+reference,uiRoot+ui,ownerPath(owner),'frontend/src/'+vue)
    if(routes)lines.push('Маршруты '+routes)
    if(row){
      const [id,priority,marks,goal,smoke,scenes]=row
      lines.push(id+' P'+priority+' · '+marks+' (функции, правила, визуал, ввод)',goal)
      if(smoke)lines.push('Проверки: '+smoke)
      if(scenes)lines.push('Сцены: '+scenes)
      const files=[...new Set(Object.values(evidence[id]||{}).flat())]
      lines.push(...files.slice(0,6))
      if(files.length>6)lines.push('Другие ссылки: compose/parity/registry.mjs · '+id)
    }else{
      lines.push('Сценарии: '+rows.map(r=>r[0]).join(' '))
    }
  }
  return lines.join('\n')
}

if(process.argv[1]&&pathToFileURL(process.argv[1]).href===import.meta.url){
  console.log(brief(process.argv[2]))
}
