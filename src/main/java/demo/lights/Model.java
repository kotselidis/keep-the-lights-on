package demo.lights;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.LongConsumer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** The weights of TiRex-2 from Hugging Face. They come the first time, are checked, and get the settings that jitCast looks for in the file. */
final class Model {

    static final long SIZE = 330_038_664;
    private static final String SUM = "17760e4eee4c14e0d8bad8b9d9ce6f5076aaeeb9d956a88b8e95cf1493a1c176";
    private static final URI FROM = URI.create("https://huggingface.co/NX-AI/TiRex-2/resolve/352636173653592b6dceb3fbeee9224ca97952a9/model.safetensors");
    private static final String FILE = "tirex2-3526361.safetensors";

    /** @param progress hears how many bytes have come */
    static Path get(Path folder, LongConsumer progress) throws Exception {
        var ready = folder.resolve(FILE);
        if (Files.exists(ready)) {
            return ready;
        }
        Files.createDirectories(folder);
        var raw = folder.resolve("model.safetensors");
        if (!Files.exists(raw) || Files.size(raw) != SIZE) {
            fetch(raw, progress);
        }
        var part = Files.createTempFile(folder, FILE, ".part");
        try {
            describe(raw, part);
            Files.move(part, ready, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(part);
        }
        Files.delete(raw);
        return ready;
    }

    private static void fetch(Path to, LongConsumer progress) throws Exception {
        var part = Files.createTempFile(to.getParent(), "model", ".part");
        try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var answer = client.send(HttpRequest.newBuilder(FROM).build(), HttpResponse.BodyHandlers.ofInputStream());
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(answer.body(), digest); var out = Files.newOutputStream(part)) {
                if (answer.statusCode() != 200) {
                    throw new IOException("Hugging Face does not give out the model (" + answer.statusCode() + ")");
                }
                var some = new byte[1 << 16];
                long count = 0;
                for (int n; (n = in.read(some)) > 0;) {
                    out.write(some, 0, n);
                    progress.accept(count += n);
                }
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(SUM)) {
                throw new IOException("The model arrived damaged. Start again to fetch it once more");
            }
            Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** Writes the file once more, with the settings of the model in its header. */
    private static void describe(Path from, Path to) throws IOException {
        var json = new ObjectMapper();
        try (var in = FileChannel.open(from); var out = FileChannel.open(to, StandardOpenOption.WRITE); InputStream settings = Model.class.getResourceAsStream("/tirex2.json")) {
            var length = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            in.read(length);
            var header = ByteBuffer.allocate(Math.toIntExact(length.flip().getLong()));
            while (header.hasRemaining() && in.read(header) >= 0) { // until it is complete
            }
            var all = (ObjectNode) json.readTree(new String(header.array(), StandardCharsets.UTF_8));
            ((ObjectNode) all.get("__metadata__")).put("tirex2.config", new String(settings.readAllBytes(), StandardCharsets.UTF_8));
            String text = json.writeValueAsString(all);
            int size = text.getBytes(StandardCharsets.UTF_8).length;
            byte[] padded = (text + " ".repeat(Math.floorMod(-size, 8))).getBytes(StandardCharsets.UTF_8);
            var both = ByteBuffer.allocate(8 + padded.length).order(ByteOrder.LITTLE_ENDIAN).putLong(padded.length).put(padded).flip();
            while (both.hasRemaining()) {
                out.write(both);
            }
            long at = in.position(), end = in.size();
            while (at < end) {
                at += in.transferTo(at, end - at, out);
            }
        }
    }

    private Model() {
    }
}
