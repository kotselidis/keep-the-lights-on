package demo.lights;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LightsTest {

    static final History HISTORY = new History();
    static Oracle oracle;

    @BeforeAll
    static void begin() throws Exception {
        Main.prepareGpu();
        oracle = new Oracle(Model.get(Path.of(System.getProperty("user.home"), ".cache/keep-the-lights-on"), bytes -> { }), HISTORY);
    }

    @AfterAll
    static void end() {
        oracle.close();
    }

    /** The numbers in the README come from here. */
    @Test
    void allDays() throws Exception {
        var days = History.days();
        assertEquals(180, days.size());
        var ahead = new ArrayList<Oracle.Ahead>();
        for (int i = 0; i < days.size(); i += 16) {
            oracle.ahead(days.subList(i, Math.min(i + 16, days.size())).stream().map(HISTORY::start).toList()).forEach(f -> ahead.add(Oracle.ahead(f, 0, true)));
        }
        double error = 0, naive = 0, inside = 0;
        double[] cost = new double[4];
        int[] dark = new int[4];
        for (int d = 0; d < days.size(); d++) {
            int s = HISTORY.start(days.get(d));
            float nuclear = (float) History.mean(HISTORY.nuclear, s - History.DAY);
            var need = ahead.get(d).need();
            for (int i = 0; i < History.DAY; i++) {
                float was = HISTORY.need[s + i];
                error += Math.abs(was - need[4][i]);
                naive += Math.abs(was - HISTORY.need[s + i - History.DAY]);
                inside += was >= need[0][i] && was <= need[8][i] ? 1 : 0;
            }
            int[] careful = Grid.plan(need[8], 0, nuclear), yesterday = Grid.plan(HISTORY.need, s - History.DAY, nuclear);
            int[][] plans = {yesterday, Grid.plan(need[4], 0, nuclear), careful, Grid.best(nuclear, HISTORY.need, s, yesterday, careful)};
            for (int p = 0; p < plans.length; p++) {
                var outcome = Grid.run(plans[p], nuclear, HISTORY.need, s);
                cost[p] += outcome.cost() / days.size();
                dark[p] += outcome.missing() > 0 ? 1 : 0;
            }
            assertTrue(Grid.run(plans[3], nuclear, HISTORY.need, s).cost() <= Grid.run(careful, nuclear, HISTORY.need, s).cost());
        }
        int all = days.size() * History.DAY;
        System.out.printf("error %.0f MW, as yesterday %.0f MW, inside the band %.0f%%%ncost %s, dark days %s (as yesterday, middle, 90%%, best)%n", error / all, naive / all, 100 * inside / all,
                Arrays.stream(cost).mapToObj("%.0f"::formatted).toList(), Arrays.toString(dark));
        assertTrue(error < 0.6 * naive);
        assertEquals(0.8, inside / all, 0.05);
        assertTrue(dark[2] < dark[1] && dark[1] < dark[0]);
        assertTrue(cost[3] < cost[2] && cost[2] < cost[1] && cost[1] < cost[0]);
    }

    @Test
    void theWindMovesTheForecast() throws Exception {
        int s = HISTORY.start(LocalDate.of(2026, 12, 9));
        var calm = oracle.ahead(s, new Oracle.Weather(0, 0.3f, 1), true);
        var windy = oracle.ahead(s, new Oracle.Weather(0, 1.7f, 1), true);
        assertTrue(History.mean(calm.need()[4], 0) > History.mean(windy.need()[4], 0) + 3000);
        assertTrue(History.mean(calm.wind(), 0) < History.mean(windy.wind(), 0));
    }

    @Test
    void cpuAndGpuAgree() throws Exception {
        int s = HISTORY.start(LocalDate.of(2026, 11, 9));
        var gpu = oracle.ahead(s, Oracle.Weather.AS_FORECAST, true).need();
        var cpu = oracle.ahead(s, Oracle.Weather.AS_FORECAST, false).need();
        for (int q = 0; q < gpu.length; q++) {
            assertArrayEquals(cpu[q], gpu[q], 100, "MW");
        }
    }

    /** Otherwise the game would be a swindle: changing the day itself must not change its forecast. */
    @Test
    void theForecastDoesNotKnowTheDay() {
        int s = HISTORY.start(LocalDate.of(2026, 11, 9));
        var before = oracle.series(s, Oracle.Weather.AS_FORECAST);
        var other = new History();
        for (float[] all : List.of(other.need, other.demand, other.wind, other.solar, other.temperature, other.windspeed, other.sunshine)) {
            Arrays.fill(all, s, all.length, -1);
        }
        var after = new Oracle(null, other).series(s, Oracle.Weather.AS_FORECAST);
        assertTrue(Arrays.deepEquals(before.target(), after.target()));
        assertTrue(Arrays.deepEquals(before.futureCovariates(), after.futureCovariates()));
    }

    @Test
    void theGridKeepsItsBooks() {
        var need = new float[History.DAY];
        Arrays.fill(need, 10_000);
        int[] enough = {10, 10, 10, 10, 10, 10}, none = new int[Grid.PARTS];
        var good = Grid.run(enough, 5000, need, 0);
        assertEquals(0, good.missing());
        assertEquals(5000 * 24 * Grid.FUEL, good.cost(), 1);
        var bad = Grid.run(none, 5000, need, 0);
        assertEquals(5000 * 24 - Grid.BATTERY / 2.0, bad.missing(), 1, "Only the battery helps");
        assertEquals(bad.missing() * Grid.DARK, bad.darkness(), 1);
        assertEquals(2000, bad.dark()[0], 1, "The battery gives 3 GW at most");
        assertArrayEquals(enough, Grid.plan(need, 0, 5000));
        assertArrayEquals(new int[] {0, Grid.MOST, 1, 2, 3, 4}, Grid.checked(new int[] {-5, 1000, 1, 2, 3, 4}));
        assertThrows(IllegalArgumentException.class, () -> Grid.checked(new int[3]));
    }

    @Test
    void onlyItsOwnPageMayUseIt() {
        assertTrue(Door.ours("http://localhost:8180", 8180));
        assertFalse(Door.ours("http://example.org", 8180));
    }
}
