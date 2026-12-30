package demo.lights;

import java.util.Arrays;

/** A very simple power grid: stations that one starts for four hours, a battery, and prices that are made up but have the right size. */
final class Grid {

    static final int PARTS = 6; // of a day
    static final int LONG = History.DAY / PARTS; // half hours
    static final int STATION = 500; // MW
    static final int MOST = 90; // stations
    static final int BATTERY = 12_000; // MWh, half full in the beginning
    static final int FLOW = 3_000; // MW in or out of the battery
    private static final double HOURS = 0.5;
    // pounds
    static final double FUEL = 80; // for each MWh
    static final double IDLE = 25; // for each MWh that a running station could have made
    static final double START = 15_000; // for each station
    static final double DARK = 6_000; // for each MWh that is missing

    /** @param dark MW that are missing in each half hour @param stored MWh at its end */
    record Outcome(float[] dark, float[] stored, double fuel, double idle, double starts, double darkness) {

        double cost() {
            return fuel + idle + starts + darkness;
        }

        /** MWh that were missing. */
        double missing() {
            double sum = 0;
            for (float d : dark) {
                sum += d * HOURS;
            }
            return sum;
        }
    }

    /** @param plan how many stations run in each part of the day @param nuclear MW that are always there @param need MW in each half hour, from the first one on */
    static Outcome run(int[] plan, float nuclear, float[] need, int first) {
        var dark = new float[History.DAY];
        var stored = new float[History.DAY];
        double battery = BATTERY / 2.0, fuel = 0, idle = 0, starts = 0;
        for (int i = 0; i < History.DAY; i++) {
            int stations = plan[i / LONG];
            if (i > 0 && i % LONG == 0) {
                starts += Math.max(0, stations - plan[i / LONG - 1]) * START;
            }
            double can = stations * STATION, wanted = Math.max(0, need[first + i] - nuclear), made = Math.min(can, wanted);
            if (wanted > can) {
                double out = Math.min(wanted - can, Math.min(FLOW, battery / HOURS));
                battery -= out * HOURS;
                dark[i] = (float) (wanted - can - out);
            } else {
                double in = Math.min(can - wanted, Math.min(FLOW, (BATTERY - battery) / HOURS));
                battery += in * HOURS;
                made += in;
            }
            fuel += made * HOURS * FUEL;
            idle += (can - made) * HOURS * IDLE;
            stored[i] = (float) battery;
        }
        fuel -= (battery - BATTERY / 2.0) * FUEL; // what is in the battery at the end is worth something
        var outcome = new Outcome(dark, stored, fuel, idle, starts, 0);
        return new Outcome(dark, stored, fuel, idle, starts, outcome.missing() * DARK);
    }

    /** Enough stations for the highest need in each part of the day. */
    static int[] plan(float[] need, int first, float nuclear) {
        var plan = new int[PARTS];
        for (int i = 0; i < History.DAY; i++) {
            int stations = (int) Math.ceil((need[first + i] - nuclear) / STATION);
            plan[i / LONG] = Math.clamp(Math.max(plan[i / LONG], stations), 0, MOST);
        }
        return plan;
    }

    /** The cheapest plan that can be found by changing one or two parts at a time, if one knows the day already. Never worse than those given. */
    static int[] best(float nuclear, float[] need, int first, int[]... from) {
        int[] best = null;
        double least = Double.MAX_VALUE;
        for (int[] given : from) {
            int[] plan = given.clone();
            double cost = run(plan, nuclear, need, first).cost();
            for (boolean better = true; better;) {
                better = false;
                for (int a = 0; a < PARTS; a++) {
                    for (int b = a; b < PARTS; b++) {
                        int wasA = plan[a], wasB = plan[b], bestA = wasA, bestB = wasB;
                        for (int x = Math.max(0, wasA - 12); x <= Math.min(MOST, wasA + 12); x++) {
                            for (int y = Math.max(0, wasB - 12); y <= Math.min(MOST, wasB + 12); y++) {
                                plan[a] = x;
                                plan[b] = y; // the only one if a and b are the same
                                double now = run(plan, nuclear, need, first).cost();
                                if (now < cost - 1e-6) {
                                    cost = now;
                                    bestA = plan[a];
                                    bestB = y;
                                    better = true;
                                }
                            }
                        }
                        plan[a] = bestA;
                        plan[b] = bestB;
                    }
                }
            }
            if (cost < least) {
                least = cost;
                best = plan;
            }
        }
        return best;
    }

    static int[] checked(int[] plan) {
        if (plan == null || plan.length != PARTS) {
            throw new IllegalArgumentException("A plan has " + PARTS + " parts");
        }
        return Arrays.stream(plan).map(n -> Math.clamp(n, 0, MOST)).toArray();
    }

    private Grid() {
    }
}
