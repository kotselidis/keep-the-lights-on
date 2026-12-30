package demo.lights;

import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.WebSocketConnection;
import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.jboss.logging.Logger;
import tools.jackson.databind.ObjectMapper;

/** The page asks, and waits for the answer before it asks the same again. */
@Singleton
@WebSocket(path = "/desk")
public class DeskSocket {

    record Wish(String ask, String date, Float warmer, Float wind, Float sun, Boolean gpu, int[] plan) {
    }

    @Inject
    Desk desk;
    @Inject
    ObjectMapper json;

    @OnOpen
    @Blocking
    void open(WebSocketConnection page) {
        say(page, "hello", Map.of("software", Machine.software(), "special", Desk.SPECIAL));
    }

    @OnTextMessage
    @Blocking
    void ask(String message, WebSocketConnection page) {
        try {
            var wish = json.readValue(message, Wish.class);
            switch (wish.ask) {
                case "load" -> {
                    String waiting = desk.waiting();
                    say(page, "load", Map.of("load", desk.load(), "waiting", waiting == null ? "" : waiting));
                }
                case "day" -> say(page, "morning", desk.morning(wish.date));
                case "forecast" -> later(page, "forecast", desk.forecast(LocalDate.parse(wish.date), new Oracle.Weather(wish.warmer, wish.wind, wish.sun), wish.gpu));
                case "play" -> later(page, "evening", desk.play(LocalDate.parse(wish.date), wish.plan));
                default -> throw new IllegalArgumentException("Nobody knows what " + wish.ask + " is");
            }
        } catch (RuntimeException e) {
            sorry(page, e);
        }
    }

    private void later(WebSocketConnection page, String kind, CompletableFuture<?> what) {
        what.whenComplete((is, problem) -> {
            if (problem == null) {
                say(page, kind, is);
            } else {
                sorry(page, problem);
            }
        });
    }

    private void sorry(WebSocketConnection page, Throwable problem) {
        Logger.getLogger("Lights").error("That did not work", problem);
        say(page, "sorry", "That did not work. The terminal says why.");
    }

    private void say(WebSocketConnection page, String kind, Object is) {
        try {
            page.sendTextAndAwait(json.writeValueAsString(Map.of("kind", kind, "is", is)));
        } catch (RuntimeException e) { // the page left just now
            Logger.getLogger("Lights").debug("Nobody listens", e);
        }
    }
}
