package vorlix.core

import kotlin.test.*

class VaultTest {
    private val vault = Vault().upsert(Entry(id = "1", title = "Почта", password = "secret-one"), 1)
    private fun session() = VaultSession.create("master-password".toCharArray(), 8192, 1).first

    @Test fun roundTrip() {
        val data = session().seal(vault)
        assertEquals(vault, VaultSession.open(data, "master-password".toCharArray()).second)
        assertFalse(data.decodeToString().contains("secret-one"))
    }
    @Test fun recoveryKey() {
        val (s, key) = VaultSession.create("master-password".toCharArray(), 8192, 1)
        val data = s.seal(vault)
        assertEquals(vault, VaultSession.openWithRecovery(data, key.lowercase()).second)
        val other = VaultSession.create("x".toCharArray(), 8192, 1).second
        assertFails { VaultSession.openWithRecovery(data, other) }
    }
    @Test fun journalKeeps30Days() {
        val v = vault.log("Вход", 0).log("Вход", 31L * 86_400_000)
        assertEquals(1, v.events.size)
        assertEquals(1, v.upsert(vault.entries[0], 5).events.size)
    }
    @Test fun mergeKeepsBothPasswords() {
        val phone = vault.upsert(vault.entries[0].copy(password = "phone"), 2)
        val pc = vault.upsert(vault.entries[0].copy(password = "pc"), 3)
        for (m in listOf(phone.merge(pc), pc.merge(phone))) {
            assertEquals("pc", m.entries.single().password)
            assertTrue(m.entries[0].history.any { it.password == "phone" })
        }
        assertTrue(phone.merge(vault.delete("1", 4)).entries[0].deleted)
    }
    @Test fun health() {
        val list = listOf(Entry(id = "a", title = "a", password = "abc"), Entry(id = "b", title = "b", password = "abc"))
        assertEquals("слабый, повторяется", issues(list)["a"])
        assertFalse(isWeak("Long-Password-2026"))
    }
    @Test fun wrongPassword() {
        val data = session().seal(vault)
        assertFails { VaultSession.open(data, "wrong".toCharArray()) }
    }
    @Test fun tampering() {
        val data = session().seal(vault)
        data[data.lastIndex] = (data.last() + 1).toByte()
        assertFails { VaultSession.open(data, "master-password".toCharArray()) }
    }
    @Test fun freshNonce() {
        val s = session()
        assertFalse(s.seal(vault).contentEquals(s.seal(vault)))
    }
    @Test fun lockedSessionCannotSeal() {
        val s = session(); s.close()
        assertFails { s.seal(vault) }
    }
    @Test fun historyAndDelete() {
        val changed = vault.upsert(vault.entries[0].copy(password = "two"), 2)
        assertEquals("secret-one", changed.entries[0].history.single().password)
        assertEquals("", changed.delete("1", 3).entries[0].password)
    }
}
