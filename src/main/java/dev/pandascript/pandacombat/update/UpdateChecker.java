package dev.pandascript.pandacombat.update;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pandascript.pandacombat.util.Sched;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Asks the PandaScript update API whether a newer PandaCombat is out, at start and every six hours. */
public final class UpdateChecker {

    private static final String API = "https://api.pandadevv.dev/checkupdate/pandacombat/";
    private static final long PERIOD_HOURS = 6;

    private final Sched sched;
    private final Logger log;
    private final String running;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile String newer;
    private Sched.Cancellable timer;

    public UpdateChecker(Sched sched, Logger log, String running) {
        this.sched = sched;
        this.log = log;
        this.running = running;
    }

    public void start() {
        sched.async(this::check);
        timer = sched.asyncTimer(PERIOD_HOURS, PERIOD_HOURS, TimeUnit.HOURS, this::check);
    }

    public void stop() {
        if (timer != null) {
            timer.cancel();
        }
    }

    /** The newer version that is out, or null while this one is the latest (or the check hasn't answered yet). */
    public String newer() {
        return newer;
    }

    private void check() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + URLEncoder.encode(running, StandardCharsets.UTF_8)))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "PandaCombat/" + running)
                .GET()
                .build();
        String latest;
        boolean update;
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warning("Update check failed: the update server answered " + response.statusCode() + ".");
                return;
            }
            JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
            update = body.get("update").getAsBoolean();
            latest = body.get("currentVersion").getAsString();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (Exception e) {
            log.warning("Update check failed: " + e);
            return;
        }
        if (!update) {
            newer = null;
            return;
        }
        if (!latest.equals(newer)) {
            log.warning("PandaCombat " + latest + " is out (this server runs " + running + "). Download: "
                    + "https://github.com/PandaScript-Studios/PandaCombat/releases/latest");
        }
        newer = latest;
    }
}
