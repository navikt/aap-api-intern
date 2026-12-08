package no.nav.aap.api.mineaap


data class SakMedBehandlingerVisning(
    val saksnummer: String,
    val sakStatus: MineAapSakStatus,
    val ytelsesstatus: MineAapYtelseStatus,
    val behandlinger: List<BehandlingVisningResponse>,
)
enum class MineAapSakStatus {
    SOKNAD_UNDER_BEHANDLING,
    REVURDERING_UNDER_BEHANDLING,
    FERDIGBEHANDLET,
}
enum class MineAapYtelseStatus {
    FOR_VEDTAK,
    LOPENDE,
    AVSLUTTET,
}
