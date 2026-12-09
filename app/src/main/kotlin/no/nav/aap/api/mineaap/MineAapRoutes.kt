package no.nav.aap.api.mineaap

import com.papsign.ktor.openapigen.route.path.normal.NormalOpenAPIRoute
import com.papsign.ktor.openapigen.route.path.normal.get
import com.papsign.ktor.openapigen.route.response.respond
import com.papsign.ktor.openapigen.route.route
import no.nav.aap.api.CallIdHeader
import no.nav.aap.api.arena.ArenaService
import no.nav.aap.api.hentAllePersonidenter
import no.nav.aap.api.kelvin.KelvinSakService
import no.nav.aap.api.pdl.IPdlGateway
import no.nav.aap.api.postgres.BehandlingVisningRepository
import no.nav.aap.api.postgres.BehandlingsRepository
import no.nav.aap.api.postgres.SakStatusRepository
import no.nav.aap.api.receiveCall
import no.nav.aap.api.sak.KelvinStatus
import no.nav.aap.api.sak.YtelseStatus
import no.nav.aap.api.util.auth.authorizedClientIds
import no.nav.aap.komponenter.config.requiredConfigForKey
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.server.auth.personBruker
import javax.sql.DataSource

fun NormalOpenAPIRoute.mineAaapApi(
    dataSource: DataSource,
    pdlGateway: IPdlGateway,
    arenaService: ArenaService,
) {
    route("/mine-aap") {
        authorizedClientIds(
            requiredConfigForKey("MINE_AAP_CLIENT_ID")
        )
        route("/saker-med-behandlinger") {
            get<Unit, List<SakMedBehandlingerVisning>> {
                val personIdenter = hentAllePersonidenter(listOf(personBruker().pid), pdlGateway)
                val sakerMedeBhandlingerVisning = dataSource.transaction { connection ->
                    val behandlingVisningRepository = BehandlingVisningRepository(connection)
                    val saker = KelvinSakService(
                        SakStatusRepository(connection),
                        BehandlingsRepository(connection),
                    ).hentSakStatusUtenOppgaveoppslag(personIdenter)
                    saker.map { sakStatus ->
                        SakMedBehandlingerVisning(
                            saksnummer = sakStatus.sakId,
                            sakStatus = when (sakStatus.statusKode) {
                                KelvinStatus.FERDIGBEHANDLET -> MineAapSakStatus.FERDIGBEHANDLET
                                KelvinStatus.REVURDERING_UNDER_BEHANDLING -> MineAapSakStatus.REVURDERING_UNDER_BEHANDLING
                                KelvinStatus.SOKNAD_UNDER_BEHANDLING -> MineAapSakStatus.SOKNAD_UNDER_BEHANDLING
                            },
                            ytelsesstatus = when (sakStatus.ytelsestatus) {
                                YtelseStatus.AVSLUTTET -> MineAapYtelseStatus.AVSLUTTET
                                YtelseStatus.FOR_VEDTAK -> MineAapYtelseStatus.FOR_VEDTAK
                                YtelseStatus.LOPENDE -> MineAapYtelseStatus.LOPENDE
                            },
                            behandlinger = behandlingVisningRepository
                                .hentBehandlingVisninger(saksnummer = sakStatus.sakId)
                                .map { it.tilResponse() },
                        )
                    }
                }
                respond(sakerMedeBhandlingerVisning)
            }
        }
        route("/arena/person/aktivt-vedtak") {
            get<CallIdHeader, Boolean> { callIdHeader ->
                val callId = receiveCall(callIdHeader)
                val harAktivtVedtakIArena = arenaService.harAktiveVedtak(
                    callId = callId,
                    personidentifikator = personBruker().pid
                )
                respond(harAktivtVedtakIArena)
            }
        }
    }
}
