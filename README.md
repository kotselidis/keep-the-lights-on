# Keep the Lights On

**You run Britain's power grid. Read tomorrow's forecast, choose how many power stations to start, and then the real day comes.**

![Halfway through 9 November 2026 with too few stations: the Midlands are dark](media/dark.jpg)

When the wind drops, power stations have to take over, and they must be told before it happens. This demo gives you that decision for 180 real days of 2026. [TiRex-2](https://huggingface.co/NX-AI/TiRex-2), a forecasting model that has never seen these days, tells you what may be needed and how sure it is. It runs on your GPU, in Java, through [jitCast](https://github.com/beestream-ai/jitCast).

## Run it

You need Java 25 and a GPU that TornadoVM supports. With [JBang](https://www.jbang.dev), one line is enough, without cloning anything:

```bash
jbang lights@kotselidis/keep-the-lights-on
```

Or clone this repository, and build, test and start it:

```bash
./run.sh
```

Then open http://localhost:8180. The first start fetches the model (330 MB) from Hugging Face into `~/.cache/keep-the-lights-on`. The demo ends when you close the page.

| Setting | What it does |
| --- | --- |
| `PORT=9000` | uses another port |
| `KEEP=true` | keeps running when the page closes |
| `DATA=/some/folder` | keeps the model somewhere else |

Java may use up to 6 GB of memory.

## How to play

1. **Choose a day.** The grey line is today. The orange band is what may be needed tomorrow, beyond what wind and sun give.
2. **Ask what if.** Make tomorrow warmer, calmer or darker, and the forecast follows while you drag.
3. **Drag the six blue bars**, or use the arrow keys. They start as the plan that would have been right for today. **Most likely** and **Cover 90%** fill them from the forecast.
4. **Start the day.** The white line shows what was really needed. Where it stays above your bars for longer than the battery lasts, regions go dark.

At the end you see what you paid, what TiRex-2 would have paid, and the best plan for somebody who knows the day already. Switch between **CPU and GPU** at the top right to see what the GPU does for the sliders.

## How good is the forecast?

Over all 180 days from 1 July to 28 December 2026:

| Plan | Days with lights out | Mean cost of a day |
| --- | --- | --- |
| The same as yesterday | 94 | £169m |
| The most likely forecast | 66 | £62m |
| Enough for 90% | 7 | £36m |
| Knowing the day already | 2 | £32m |

The most likely forecast is not the best plan. Too little power costs far more than too much, so it is the uncertainty that makes the forecast useful.

The forecast is wrong by 1.8 GW on average, and "the same as yesterday" by 3.9 GW. The band is meant to hold 80% of the half hours, and it holds 78%.

## How it works

- **TiRex-2** reads six weeks of power and weather, with the weather forecast for tomorrow, and gives nine levels from 10% to 90% for each half hour. A test makes sure that nothing of the day itself gets in.
- **[jitCast](https://github.com/beestream-ai/jitCast)** runs the model in Java, and **[TornadoVM](https://github.com/beehive-lab/TornadoVM)** brings it to the GPU.
- **Quarkus** serves the page and keeps the real day to itself until you have decided.

## What is real and what is not

- **Real:** wind, solar, nuclear and total power of Great Britain, the weather, and the weather forecasts made a day ahead.
- **Invented:** the prices, the battery (12 GWh, 3 GW, half full at midnight) and the stations. A station is any 0.5 GW that can be switched on for four hours: fuel costs £80 per MWh, waiting £25 per MWh, a start £15,000, and missing power £6,000 per MWh.
- "What is needed" is all power that was made or imported, without wind and sun.
- Nuclear power is taken to be the same as the day before. Which regions go dark is chance.
- "What if" changes only the forecast. The real day comes with the weather that it had.
- The temperature matters in winter. In summer, the model reacts to it in ways that make little sense.
- There is no holiday switch: telling TiRex-2 about holidays did not change its forecasts.
- Northern Ireland has a grid of its own and is not on the map.

## Where it was tested

On a MacBook with an M4 Pro and 48 GB, with Metal. One forecast takes about 0.08 s on the GPU and 3.3 s on the CPU. It has not been run on an NVIDIA GPU yet.

## Data and licences

- Power: [NESO](https://www.neso.energy/data-portal), Historic GB Generation Mix. Supported by National Energy SO Open Data.
- Weather: [Open-Meteo](https://open-meteo.com), CC BY 4.0, averaged over a few places.
- Coast: [Natural Earth](https://www.naturalearthdata.com), public domain.
- Model: TiRex-2 by NX-AI, Apache License 2.0.

The code is under the Apache License 2.0.
