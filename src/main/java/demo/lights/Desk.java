package demo.lights;

import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** The control room. It knows how each day went, but tells it only after the plan is made. */
@ApplicationScoped
public class Desk {

    private static final Logger LOG = Logger.getLogger("Lights");
    private static final int BEFORE = 24; // half hours of the day before that the page shows
    private static final int MIDDLE = 4; // of the levels
    private static final int CAREFUL = 8;

    /** @param before MW needed in the hours before midnight @param nuclear MW that are always there @param yesterday the plan that would have been right the day before */
    record Morning(LocalDate date, String title, float[] before, float nuclear, int[] yesterday, float[] temperature, float[] windspeed, float[] sunshine) {
    }

    record Forecast(LocalDate date, Oracle.Ahead ahead, int[] middle, int[] careful, Oracle.Weather what) {
    }

    record Bill(String who, int[] plan, double cost, double missing, Grid.Outcome outcome) {
    }

    record Evening(LocalDate date, float[] need, float[] demand, float[] wind, float[] solar, float[] temperature, List<Bill> bills) {
    }

    record Special(String name, LocalDate date) {
    }

    /** Found by looking through all days. */
    static final List<Special> SPECIAL = List.of(new Special("The wind stops", LocalDate.of(2026, 11, 9)), new Special("Stormy", LocalDate.of(2026, 12, 23)), new Special("Sunny", LocalDate.of(2026, 7, 12)),
            new Special("Christmas Day", LocalDate.of(2026, 12, 25)), new Special("TiRex was wrong", LocalDate.of(2026, 10, 22)));

    @ConfigProperty(name = "lights.data")
    Path data;

    private final History history = new History();
    private final Machine machine = new Machine();
    private final ExecutorService thinker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("oracle").factory());
    private final CompletableFuture<Oracle> oracle = new CompletableFuture<>();
    private volatile String said = "Waking up";

    void start(@Observes StartupEvent event) {
        machine.watch();
        thinker.submit(() -> {
            try {
                var model = Model.get(data, bytes -> said = "Fetching TiRex-2 from Hugging Face: %d of %d MB".formatted(bytes / 1_000_000, Model.SIZE / 1_000_000));
                said = "TiRex-2 warms up";
                var made = new Oracle(model, history);
                made.ahead(history.start(SPECIAL.getFirst().date), Oracle.Weather.AS_FORECAST, true); // compiles the kernels
                oracle.complete(made);
                LOG.info("Ready");
            } catch (Throwable t) {
                LOG.error("The forecast does not work", t);
                said = "TiRex-2 did not start: " + t.getMessage();
                oracle.completeExceptionally(t);
            }
        });
    }

    void stop(@Observes ShutdownEvent event) {
        thinker.submit(() -> {
            if (oracle.isDone() && !oracle.isCompletedExceptionally()) {
                oracle.join().close();
            }
        });
        thinker.shutdown();
    }

    /** What the page says until all is ready, or null. */
    String waiting() {
        return oracle.isDone() && !oracle.isCompletedExceptionally() ? null : said;
    }

    Machine.Load load() {
        return machine.load();
    }

    /** @param wish a date, or anything else for a day by chance */
    Morning morning(String wish) {
        var days = History.days();
        LocalDate date;
        try {
            date = LocalDate.parse(wish);
        } catch (RuntimeException e) {
            date = days.get(ThreadLocalRandom.current().nextInt(days.size()));
        }
        if (!days.contains(date)) {
            throw new IllegalArgumentException("This day is not in the data");
        }
        int s = history.start(date);
        float nuclear = nuclear(s);
        return new Morning(date, date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.UK)), Arrays.copyOfRange(history.need, s - BEFORE, s), nuclear,
                Grid.plan(history.need, s - History.DAY, nuclear), day(history.temperatureAhead, s), day(history.windspeedAhead, s), day(history.sunshineAhead, s));
    }

    /** What nuclear power stations made the day before. */
    private float nuclear(int start) {
        return (float) History.mean(history.nuclear, start - History.DAY);
    }

    CompletableFuture<Forecast> forecast(LocalDate date, Oracle.Weather what, boolean gpu) {
        if (!History.days().contains(date)) {
            throw new IllegalArgumentException("This day is not in the data");
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                int s = history.start(date);
                float nuclear = nuclear(s);
                var ahead = oracle.join().ahead(s, what, gpu);
                return new Forecast(date, ahead, Grid.plan(ahead.need()[MIDDLE], 0, nuclear), Grid.plan(ahead.need()[CAREFUL], 0, nuclear), what);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, thinker);
    }

    /** The day as it really was, with the player's plan, the one of the machine, and the best one. */
    CompletableFuture<Evening> play(LocalDate date, int[] wish) {
        int[] plan = Grid.checked(wish);
        return forecast(date, Oracle.Weather.AS_FORECAST, true).thenApply(f -> {
            int s = history.start(date);
            float nuclear = nuclear(s);
            int[] best = Grid.best(nuclear, history.need, s, plan, f.careful, Grid.plan(history.need, s, nuclear));
            return new Evening(date, day(history.need, s), day(history.demand, s), day(history.wind, s), day(history.solar, s), day(history.temperature, s),
                    List.of(bill("You", plan, nuclear, s), bill("TiRex-2 at 90%", f.careful, nuclear, s), bill("Knowing the day", best, nuclear, s)));
        });
    }

    private Bill bill(String who, int[] plan, float nuclear, int start) {
        var outcome = Grid.run(plan, nuclear, history.need, start);
        return new Bill(who, plan, outcome.cost(), outcome.missing(), outcome);
    }

    private static float[] day(float[] of, int start) {
        return Arrays.copyOfRange(of, start, start + History.DAY);
    }
}
