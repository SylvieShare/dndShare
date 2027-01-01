import assert from 'node:assert/strict'
import {originFixtures} from './wizard-origins-review.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const version=process.argv[4]
const profile=originFixtures().find(p=>p.version===version)
assert.ok(profile,'Pass 2014 or 2024')
const {id,race,subrace,charClass,subclass,variant,configure}=profile
const selected=Object.fromEntries(Object.entries({race,subrace,charClass,subclass}).filter(([,v])=>v).map(([k,v])=>[k,v.id]))
const seed=Buffer.from(JSON.stringify({version,step:2,name:'Мира',editionId:id,raceVariant:variant,selected})).toString('base64')
const api=fixtureApi(true,{configure})
await sheetFixture(api,'profile-'+version,'wizard-profile','WizardProfileTest',['-e','edition',String(id),'-e','seed',seed])
assert.ok(api.requests.includes('GET /handbook/sync'))
assert.ok(!api.requests.some(r=>/^(PUT|PATCH|POST|DELETE) \/chars?\b/.test(r)))
console.log('Android verified the '+version+' class profile without saving a character')
