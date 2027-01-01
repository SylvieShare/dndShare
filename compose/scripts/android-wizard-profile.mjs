import assert from 'node:assert/strict'
import {originFixtures} from './wizard-origins-review.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const version=process.argv[4]
const profile=originFixtures().find(p=>p.version===version)
assert.ok(profile,'Pass 2014 or 2024')
const {id,race,subrace,charClass,subclass,variant,configure,owner,background,grant}=profile
const kit=process.argv.includes('--background')
const selected=Object.fromEntries(Object.entries(kit?{race,subrace,charClass:owner,background}:{race,subrace,charClass,subclass}).filter(([,v])=>v).map(([k,v])=>[k,v.id]))
const extra=kit?{equipmentChoices:grant.kit,choices:Object.fromEntries(Object.entries(grant.selected)
  .map(([k,v])=>['background:'+k,[String(v)]]))}:{}
const seed=Buffer.from(JSON.stringify({version,step:kit?3:2,name:'Мира',editionId:id,raceVariant:variant,selected,...extra})).toString('base64')
const args=['-e','edition',String(id),'-e','seed',seed]
if(kit)args.push('-e','replacement',String(background.data.item_choices[0].option_item_ids[1]))
const api=fixtureApi(true,{configure})
await sheetFixture(api,(kit?'background-':'profile-')+version,'wizard-profile','WizardProfileTest',args)
assert.ok(api.requests.includes('GET /handbook/sync'))
assert.ok(!api.requests.some(r=>/^(PUT|PATCH|POST|DELETE) \/chars?\b/.test(r)))
console.log('Android verified the '+version+(kit?' background':' class')+' profile without saving a character')
