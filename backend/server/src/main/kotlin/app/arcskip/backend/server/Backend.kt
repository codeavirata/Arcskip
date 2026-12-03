package app.arcskip.backend.server

import app.arcskip.backend.AttemptLedger
import app.arcskip.backend.HmacSeedResolver
import app.arcskip.backend.InMemoryAttemptLedger
import app.arcskip.backend.InMemoryManifestStore
import app.arcskip.backend.InMemoryReceiptBook
import app.arcskip.backend.InMemoryRunStore
import app.arcskip.backend.InMemoryShadowStore
import app.arcskip.backend.IntegrityDecoder
import app.arcskip.backend.ManifestStore
import app.arcskip.backend.ReceiptBook
import app.arcskip.backend.RunStore
import app.arcskip.backend.SeedPublisher
import app.arcskip.backend.ServiceConfig
import app.arcskip.backend.ShadowStore
import app.arcskip.backend.TrustConfig
import app.arcskip.backend.ValidationService
import app.arcskip.backend.boards.Boards
import app.arcskip.backend.boards.InMemoryRedis
import app.arcskip.backend.boards.League
import app.arcskip.backend.boards.ReceiptLookup
import app.arcskip.backend.boards.ReceiptView
import app.arcskip.backend.boards.RedisLike
import app.arcskip.backend.boards.RegionLookup
import app.arcskip.wire.RunSink
import java.security.PrivateKey

class BackendConfig(
    val packageName: String,
    val dailySecret: ByteArray,
    val receiptSecret: ByteArray,
    val sessionSecret: ByteArray,
    val eventKey: String,
    val manifestKey: PrivateKey,
    val service: ServiceConfig = ServiceConfig(TrustConfig(packageName)),
)

/** Everything the HTTP layer talks to, assembled once. Storage defaults to memory; production passes Postgres and Redis adapters. */
class Backend(
    val cfg: BackendConfig,
    val clock: () -> Long,
    decoder: IntegrityDecoder,
    val redis: RedisLike = InMemoryRedis(clock),
    val runs: RunStore = InMemoryRunStore(),
    val shadow: ShadowStore = InMemoryShadowStore(),
    val attempts: AttemptLedger = InMemoryAttemptLedger(),
    val receipts: ReceiptBook = InMemoryReceiptBook(),
    manifests: ManifestStore = InMemoryManifestStore(),
    regions: RegionLookup = RegionLookup { null },
    newRid: (() -> ByteArray)? = null,
    /** Null means POST /v1/login answers 501: no sign-in is configured. */
    val exchanger: AuthCodeExchanger? = null,
) {
    val seeds = HmacSeedResolver(cfg.dailySecret, clock)
    val boards = Boards(redis, regions)
    val league = League(redis)
    val publisher = SeedPublisher(cfg.dailySecret, cfg.manifestKey, manifests)
    val sessions = SessionTokens(cfg.sessionSecret, clock)
    private val sink = RunSink { run -> boards.record(run); league.onDailyRun(run) }
    val validation: ValidationService =
        if (newRid != null) ValidationService(cfg.service, clock, seeds, decoder, runs, shadow, attempts, receipts, cfg.receiptSecret, sink, newRid)
        else ValidationService(cfg.service, clock, seeds, decoder, runs, shadow, attempts, receipts, cfg.receiptSecret, sink)
    val rewards = RewardCallbacks(cfg.eventKey, validation, defaultSeedId = { app.arcskip.backend.ServerSeeds.dailyId(app.arcskip.backend.ServerSeeds.todayUtc(clock())) })

    /** What the Play Games audit needs to look a receipt up. */
    val receiptLookup = ReceiptLookup { rid -> receipts.byRid(rid)?.let { ReceiptView(it.playerId, it.packedScore, it.shadow) } }
}
