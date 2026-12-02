package no.nav.aap.api.postgres

import no.nav.aap.api.mineaap.BehandlingHendelseIntern
import no.nav.aap.api.mineaap.BehandlingHendelseProgresjonIntern
import no.nav.aap.api.mineaap.BehandlingVisningIntern
import no.nav.aap.api.mineaap.BehandlingVisningTypeIntern
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.dbtest.TestDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.LocalDateTime

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BehandlingVisningRepositoryTest {
    private lateinit var dataSource: TestDataSource

    @BeforeAll
    fun setUp() {
        dataSource = TestDataSource()
    }

    @AfterAll
    fun tearDown() {
        dataSource.close()
    }

    @Test
    fun `lagrer og henter behandling med hendelser`() {
        val behandling = behandlingVisning(
            referanse = "ref-1",
            hendelser = listOf(
                BehandlingHendelseIntern.SøknadMottatt(
                    sistEndret = LocalDateTime.of(2025, 1, 2, 10, 15, 30, 123_000_000),
                    progresjon = BehandlingHendelseProgresjonIntern.FULLFØRT,
                ),
                BehandlingHendelseIntern.AlderLovvalgMedlemskap(
                    sistEndret = LocalDateTime.of(2025, 1, 3, 8, 0),
                    progresjon = BehandlingHendelseProgresjonIntern.AKTIV,
                    status = BehandlingHendelseIntern.AlderLovvalgMedlemskap.Status.VENTER_PÅ_INFORMASJON_FRA_UTENLANDSKE_MYNDIGHETER,
                ),
                BehandlingHendelseIntern.NavKontor(
                    sistEndret = LocalDateTime.of(2025, 1, 4, 8, 0),
                    progresjon = BehandlingHendelseProgresjonIntern.AKTIV,
                    status = BehandlingHendelseIntern.NavKontor.Status.PURRET_PÅ_LEGERERKLÆRING,
                ),
                BehandlingHendelseIntern.Nay(
                    sistEndret = LocalDateTime.of(2025, 1, 5, 8, 0),
                    progresjon = BehandlingHendelseProgresjonIntern.AKTIV,
                    status = BehandlingHendelseIntern.Nay.Status.MOTTATT_INFORMASJON_FRA_UTENLANDSKE_MYNDIGHETER,
                ),
                BehandlingHendelseIntern.FerdigBehandlet(
                    sistEndret = LocalDateTime.of(2025, 1, 6, 8, 0),
                    progresjon = BehandlingHendelseProgresjonIntern.FULLFØRT,
                    status = BehandlingHendelseIntern.FerdigBehandlet.Status.INNVILGELSE
                ),
            ),
        )

        lagre("SAK-1", behandling)

        assertThat(hent("SAK-1")).containsExactly(behandling)
    }

    @Test
    fun `lagrer og henter hendelser uten status og uten sistEndret`() {
        val behandling = behandlingVisning(
            referanse = "ref-5",
            hendelser = listOf(
                BehandlingHendelseIntern.AlderLovvalgMedlemskap(
                    sistEndret = null,
                    progresjon = BehandlingHendelseProgresjonIntern.IKKE_PÅBEGYNT,
                    status = null,
                ),
                BehandlingHendelseIntern.NavKontor(
                    sistEndret = null,
                    progresjon = BehandlingHendelseProgresjonIntern.IKKE_PÅBEGYNT,
                    status = null,
                ),
                BehandlingHendelseIntern.Nay(
                    sistEndret = null,
                    progresjon = BehandlingHendelseProgresjonIntern.IKKE_PÅBEGYNT,
                    status = null,
                ),
                BehandlingHendelseIntern.FerdigBehandlet(
                    sistEndret = null,
                    progresjon = BehandlingHendelseProgresjonIntern.IKKE_PÅBEGYNT,
                ),
            ),
        )

        lagre("SAK-5", behandling)

        assertThat(hent("SAK-5")).containsExactly(behandling)
    }

    @Test
    fun `ny lagring med samme behandlingReferanse erstatter den gamle`() {
        val første = behandlingVisning(
            referanse = "ref-2",
            avsluttet = false,
            hendelser = listOf(
                BehandlingHendelseIntern.SøknadMottatt(
                    sistEndret = LocalDateTime.of(2025, 1, 2, 10, 0),
                    progresjon = BehandlingHendelseProgresjonIntern.AKTIV,
                ),
            ),
        )
        val oppdatert = første.copy(
            avsluttet = true,
            hendelser = listOf(
                BehandlingHendelseIntern.FerdigBehandlet(
                    sistEndret = LocalDateTime.of(2025, 2, 1, 12, 0),
                    progresjon = BehandlingHendelseProgresjonIntern.FULLFØRT,
                ),
            ),
        )

        lagre("SAK-2", første)
        lagre("SAK-2", oppdatert)

        assertThat(hent("SAK-2")).containsExactly(oppdatert)
    }

    @Test
    fun `ulike behandlingReferanser for samme sak beholdes begge`() {
        val søknad = behandlingVisning(referanse = "ref-3a", type = BehandlingVisningTypeIntern.SØKNAD)
        val klage = behandlingVisning(referanse = "ref-3b", type = BehandlingVisningTypeIntern.KLAGE)

        lagre("SAK-3", søknad)
        lagre("SAK-3", klage)

        assertThat(hent("SAK-3")).containsExactly(søknad, klage)
    }

    @Test
    fun `lagrer behandling uten hendelser`() {
        val behandling = behandlingVisning(referanse = "ref-4", hendelser = emptyList())

        lagre("SAK-4", behandling)

        assertThat(hent("SAK-4")).containsExactly(behandling)
    }

    @Test
    fun `henter ikke behandlinger fra andre saksnummer`() {
        val sakA = behandlingVisning("ref-sak-a")
        val sakB = behandlingVisning("ref-sak-b")

        lagre("SAK-A", sakA)
        lagre("SAK-B", sakB)

        assertThat(hent("SAK-A")).containsExactly(sakA)
        assertThat(hent("SAK-B")).containsExactly(sakB)
    }

    @Test
    fun `returnerer tom liste når sak ikke har behandlinger`() {
        assertThat(hent("SAK-99")).isEmpty()
    }

    @Test
    fun `henter eldre behandling uten opprettet som null`() {
        dataSource.transaction {
            it.execute(
                """
                    INSERT INTO BEHANDLING_VISNING (SAKSNUMMER, BEHANDLING_REFERANSE, AVSLUTTET, BEHANDLING_TYPE)
                    VALUES (?, ?, ?, ?)
                """.trimIndent(),
            ) {
                setParams {
                    setString(1, "SAK-LEGACY")
                    setString(2, "ref-legacy")
                    setBoolean(3, false)
                    setString(4, BehandlingVisningTypeIntern.SØKNAD.toString())
                }
            }
        }

        assertThat(hent("SAK-LEGACY").single().opprettet).isNull()
    }

    private fun lagre(saksnummer: String, behandling: BehandlingVisningIntern) {
        dataSource.transaction {
            BehandlingVisningRepository(it).lagreBehandlingVisning(saksnummer, behandling)
        }
    }

    private fun hent(saksnummer: String): List<BehandlingVisningIntern> =
        dataSource.transaction { BehandlingVisningRepository(it).hentBehandlingVisninger(saksnummer) }

    private fun behandlingVisning(
        referanse: String,
        avsluttet: Boolean = false,
        type: BehandlingVisningTypeIntern = BehandlingVisningTypeIntern.SØKNAD,
        opprettet: LocalDateTime = LocalDateTime.of(2025, 1, 1, 8, 30),
        hendelser: List<BehandlingHendelseIntern> = listOf(
            BehandlingHendelseIntern.SøknadMottatt(
                sistEndret = LocalDateTime.of(2025, 1, 1, 9, 0),
                progresjon = BehandlingHendelseProgresjonIntern.FULLFØRT,
            ),
        ),
    ) = BehandlingVisningIntern(
        behandlingReferanse = referanse,
        avsluttet = avsluttet,
        behandlingType = type,
        opprettet = opprettet,
        hendelser = hendelser,
    )
}
