import { describe, expect, it } from 'vitest'
import { armorSkillRollEffects, resolveRollMode } from './rollMode'

describe('resolveRollMode', () => {
  it('cancels automatic advantage and disadvantage regardless of source count', () => {
    const result = resolveRollMode('auto', [
      { mode: 'advantage', source: 'Помощь' },
      { mode: 'advantage', source: 'Невидимость' },
      { mode: 'disadvantage', source: 'Доспех' },
    ])
    expect(result.mode).toBe('normal')
    expect(result.cancelled).toBe(true)
    expect(result.source).toContain('взаимно отменяются')
  })

  it('uses one-sided automatic effects and keeps an explicit override', () => {
    expect(resolveRollMode('auto', [{ mode: 'advantage' }]).mode).toBe('advantage')
    expect(resolveRollMode('auto', [{ mode: 'disadvantage' }]).mode).toBe('disadvantage')
    expect(resolveRollMode('normal', [{ mode: 'disadvantage' }]).mode).toBe('normal')
    expect(resolveRollMode('advantage', [{ mode: 'disadvantage' }]).mode).toBe('advantage')
    expect(resolveRollMode('disadvantage', [{ mode: 'advantage' }]).mode).toBe('disadvantage')
  })
})

describe('armorSkillRollEffects', () => {
  const armor = { stealthDisadvantage: true, body: { name: 'Кольчуга' } }

  it.each([
    [3, []],
    [3, [{ id: 3, value: 'Скрытность' }, { id: 4, value: 'Ловкость рук' }]],
    [4, [{ id: 99, value: 'Скрытность', userId: 7 }, { id: 3, value: 'Ловкость рук' }, { id: 4, value: 'Скрытность' }]],
  ])('applies the worn armor only to the base Stealth skill (%i)', (stealth, skills) => {
    const effects = armorSkillRollEffects(armor, String(stealth), skills)
    expect(effects).toEqual([{ mode: 'disadvantage', source: 'Кольчуга: помеха Скрытности' }])
    expect(resolveRollMode('auto', effects).mode).toBe('disadvantage')
    expect(armorSkillRollEffects(armor, 7 - stealth, skills)).toEqual([])
    expect(armorSkillRollEffects(armor, 99, skills)).toEqual([])
    expect(armorSkillRollEffects({ stealthDisadvantage: false }, stealth, skills)).toEqual([])
  })
})
