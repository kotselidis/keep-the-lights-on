package demo.lights;

import ai.beestream.jitcast.api.Forecast;
import ai.beestream.jitcast.api.ForecastEngine;
import ai.beestream.jitcast.api.TimeSeries;
import ai.beestream.jitcast.tirex2.cpu.CpuTiRex2Engine;
import ai.beestream.jitcast.tirex2.tornado.TornadoTiRex2Engine;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** TiRex-2 says what the next day may need. It sees the last six weeks and the weather forecast, and was never trained for this. Used by one thread. */
final class Oracle implements AutoCloseable {

    /** What if the weather were another one? @param warmer in °C @param wind and sun as factors */
    record Weather(float warmer, float wind, float sun) {

        static final Weather AS_FORECAST = new Weather(0, 1, 1);

        Weather {
            warmer = Math.clamp(warmer, -5, 5);
            wind = Math.clamp(wind, 0, 2);
            sun = Math.clamp(sun, 0, 2);
        }
    }

    /** @param need MW for each level (10% to 90%) and half hour @param wind and solar the middle ones */
    record Ahead(float[][] need, float[] wind, float[] solar, double millis, boolean gpu) {
    }

    private final Path model;
    private final History history;
    private ForecastEngine gpu;
    private ForecastEngine cpu;

    Oracle(Path model, History history) {
        this.model = model;
        this.history = history;
    }

    Ahead ahead(int start, Weather what, boolean onGpu) throws Exception {
        if (onGpu && gpu == null) {
            gpu = TornadoTiRex2Engine.load(model);
        } else if (!onGpu && cpu == null) {
            cpu = CpuTiRex2Engine.load(model);
        }
        long begin = System.nanoTime();
        var forecast = (onGpu ? gpu : cpu).forecast(List.of(series(start, what)), History.DAY).getFirst();
        return ahead(forecast, (System.nanoTime() - begin) / 1e6, onGpu);
    }

    /** Several days at once. */
    List<Forecast> ahead(List<Integer> starts) throws Exception {
        if (gpu == null) {
            gpu = TornadoTiRex2Engine.load(model);
        }
        return gpu.forecast(starts.stream().map(s -> series(s, Weather.AS_FORECAST)).toList(), History.DAY);
    }

    static Ahead ahead(Forecast forecast, double millis, boolean gpu) {
        var v = forecast.values();
        return new Ahead(positive(v[0]), positive(v[2])[4], positive(v[3])[4], millis, gpu);
    }

    private static float[][] positive(float[][] levels) {
        float[][] all = new float[levels.length][];
        for (int q = 0; q < all.length; q++) {
            all[q] = levels[q].clone();
            for (int i = 0; i < all[q].length; i++) {
                all[q][i] = Math.max(0, all[q][i]);
            }
        }
        return all;
    }

    /** The day itself is in it only as a weather forecast that was made the day before. */
    TimeSeries series(int start, Weather what) {
        int from = start - History.SEEN;
        float[][] seen = {part(history.need, from), part(history.demand, from), part(history.wind, from), part(history.solar, from)};
        float[][] weather = {weather(history.temperature, history.temperatureAhead, start), weather(history.windspeed, history.windspeedAhead, start),
                weather(history.sunshine, history.sunshineAhead, start)};
        for (int i = History.SEEN; i < History.SEEN + History.DAY; i++) {
            weather[0][i] += what.warmer;
            weather[1][i] *= what.wind;
            weather[2][i] *= what.sun;
        }
        return new TimeSeries(seen, null, weather);
    }

    private static float[] part(float[] of, int from) {
        return Arrays.copyOfRange(of, from, from + History.SEEN);
    }

    private static float[] weather(float[] was, float[] ahead, int start) {
        float[] all = Arrays.copyOfRange(was, start - History.SEEN, start + History.DAY);
        System.arraycopy(ahead, start, all, History.SEEN, History.DAY);
        return all;
    }

    @Override
    public void close() {
        if (gpu != null) {
            gpu.close();
        }
        if (cpu != null) {
            cpu.close();
        }
    }
}
