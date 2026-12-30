package demo.lights;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.IntStream;

/** What Britain's grid delivered in each half hour of some months, and the weather. Times are UTC, days are British ones. */
final class History {

    static final int DAY = 48; // half hours
    static final int SEEN = 2048; // half hours that the forecast looks back
    static final LocalDate FIRST = LocalDate.of(2026, 7, 1); // the model came out in June, so it cannot know these days
    static final LocalDate LAST = LocalDate.of(2026, 12, 28);
    private static final LocalDate LONG = LocalDate.of(2026, 10, 25); // has 25 hours
    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    // MW
    final float[] demand;
    final float[] wind;
    final float[] solar;
    final float[] nuclear;
    /** What is left for all the others: demand without wind and sun. */
    final float[] need;
    // °C, km/h and W/m²: how it was, and what the forecast of the day before said
    final float[] temperature;
    final float[] windspeed;
    final float[] sunshine;
    final float[] temperatureAhead;
    final float[] windspeedAhead;
    final float[] sunshineAhead;
    private final Instant begin;

    History() {
        List<String[]> rows;
        try (var in = new BufferedReader(new InputStreamReader(History.class.getResourceAsStream("/britain.csv"), StandardCharsets.UTF_8))) {
            rows = in.lines().skip(1).map(l -> l.split(",")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        begin = Instant.parse(rows.getFirst()[0] + ":00Z");
        demand = column(rows, 1);
        wind = column(rows, 2);
        solar = column(rows, 3);
        nuclear = column(rows, 4);
        temperature = column(rows, 6);
        windspeed = column(rows, 7);
        sunshine = column(rows, 8);
        temperatureAhead = column(rows, 9);
        windspeedAhead = column(rows, 10);
        sunshineAhead = column(rows, 11);
        need = new float[demand.length];
        for (int i = 0; i < need.length; i++) {
            need[i] = demand[i] - wind[i] - solar[i];
        }
    }

    private static float[] column(List<String[]> rows, int c) {
        float[] all = new float[rows.size()];
        for (int i = 0; i < all.length; i++) {
            all[i] = Float.parseFloat(rows.get(i)[c]);
        }
        return all;
    }

    /** The half hour in which a day begins. */
    int start(LocalDate day) {
        return (int) (Duration.between(begin, day.atStartOfDay(LONDON).toInstant()).toMinutes() / 30);
    }

    /** All days that one can play. */
    static List<LocalDate> days() {
        return FIRST.datesUntil(LAST.plusDays(1)).filter(d -> !d.equals(LONG)).toList();
    }

    static double mean(float[] of, int start) {
        return IntStream.range(start, start + DAY).mapToDouble(i -> of[i]).average().orElseThrow();
    }
}
