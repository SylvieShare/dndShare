package ru.dndshare.client.character

import kotlin.test.*

class NameProfilesTest {
    @Test fun preservesProfileOrderAliasesFallbackAndExclusion() {
        for (profile in nameProfiles) {
            assertTrue(profile.given.size*profile.family.size>=80)
            val race=profile.aliases.firstOrNull().orEmpty()
            assertEquals(profile.key,nameProfile(race).key)
            val first=randomDndName(race,"") { 0 }
            assertEquals(profile.given.first()+" "+profile.family.first(),first)
            assertNotEquals(first,randomDndName(race," "+first+" ") { 0 })
            assertEquals(profile.given.last()+" "+profile.family.last(),randomDndName(race,"") { it-1 })
        }
        assertEquals("half-elf",nameProfile("Half-_Elf").key)
        assertEquals("half-orc",nameProfile("Полуорк").key)
        assertEquals("fantasy",nameProfile("Путник из тумана").key)
    }
}
