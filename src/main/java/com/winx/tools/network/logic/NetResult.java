package com.winx.tools.network.logic;

/**
 * One finished test, as stored in {@code history.json} (SRS FR-N07).
 *
 * @param time          ISO instant
 * @param downMbps      null when the advanced launch skipped the download
 * @param upMbps        null when the advanced launch skipped the upload
 * @param loadedPingMs  ping while downloading; null if not measured
 * @param connection    "Ethernet", "Wi-Fi" or "" when unknown
 * @param game          game traffic test of the advanced launch; null if it was off
 * @param place         data centre that answered; null in tests before 5.1 or when unknown
 * @param local         Wi-Fi and router ping during the test; null in tests before 5.1
 */
public record NetResult(String time, Double downMbps, Double upMbps, double pingMs, double jitterMs, double lossPct,
                        Double loadedPingMs, String connection, String server, GameTest.Result game,
                        ServerPlace place, LocalLink local) {

    public NetResult(String time, Double downMbps, Double upMbps, double pingMs, double jitterMs, double lossPct,
                     Double loadedPingMs, String connection, String server, GameTest.Result game) {
        this(time, downMbps, upMbps, pingMs, jitterMs, lossPct, loadedPingMs, connection, server, game, null, null);
    }

    public NetResult with(ServerPlace place, LocalLink local) {
        return new NetResult(time, downMbps, upMbps, pingMs, jitterMs, lossPct, loadedPingMs, connection, server, game,
                place, local);
    }

    /** Where the problem is, judged from this test. */
    public Diagnosis.Verdict diagnosis() {
        return Diagnosis.judge(local, pingMs, jitterMs, lossPct, place);
    }

    public NetResult(String time, Double downMbps, Double upMbps, double pingMs, double jitterMs, double lossPct,
                     Double loadedPingMs, String connection, String server) {
        this(time, downMbps, upMbps, pingMs, jitterMs, lossPct, loadedPingMs, connection, server, null, null, null);
    }

    /**
     * Rating for a use, or null when the needed part was not measured. Games are judged by the
     * game traffic test when it ran: a steady packet stream tells more than 20 pings.
     */
    public QualityRules.Rating rate(QualityRules.Use use) {
        double down = downMbps == null ? 0 : downMbps;
        double up = upMbps == null ? 0 : upMbps;
        return switch (use) {
            case GAMES -> game != null && game.sent() > 0
                    ? QualityRules.rate(use, down, up, pingMs, game.jitterMs(), game.lossPct())
                    : QualityRules.rate(use, down, up, pingMs, jitterMs, lossPct);
            case CALLS -> downMbps == null || upMbps == null ? null : QualityRules.rate(use, down, up, pingMs, jitterMs, lossPct);
            case STREAMING_4K -> downMbps == null ? null : QualityRules.rate(use, down, up, pingMs, jitterMs, lossPct);
            case STREAM_UPLOAD -> upMbps == null ? null : QualityRules.rate(use, down, up, pingMs, jitterMs, lossPct);
        };
    }

    public String bufferbloat() {
        return loadedPingMs == null ? null : QualityRules.bufferbloat(pingMs, loadedPingMs);
    }
}
