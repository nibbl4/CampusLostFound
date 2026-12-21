package lostfound;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Client side of the protocol. A listener thread separates notifications from request responses. */
public class ServerConnection {

    public static class Response {
        private final boolean ok;
        private final String message;
        private final List<String> data;

        Response(boolean ok, String message, List<String> data) {
            this.ok = ok;
            this.message = message;
            this.data = data;
        }

        public boolean isOk() { return ok; }
        public String getMessage() { return message; }
        public List<String> getData() { return data; }
    }

    private final Socket socket;
    private final PrintWriter out;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();

    public ServerConnection(String host, int port, Consumer<String> notificationListener) throws IOException {
        socket = new Socket(host, port);
        out = new PrintWriter(socket.getOutputStream(), true);
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        Thread listener = new Thread(() -> {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith("NOTIFY|")) {
                        notificationListener.accept(line.substring(7));
                    } else {
                        lines.add(line);
                    }
                }
            } catch (IOException ignored) {
                // connection closed
            }
        }, "connection-listener");
        listener.setDaemon(true);
        listener.start();
    }

    /** Sends one command and waits for the complete reply. Fields are cleaned so they cannot break the protocol. */
    public synchronized Response request(String command, String... args) throws IOException {
        StringBuilder sb = new StringBuilder(command);
        for (String a : args) {
            sb.append("|").append(a.replace("|", " ").replace("\n", " ").trim());
        }
        out.println(sb);

        List<String> reply = new ArrayList<>();
        try {
            String line;
            while (!(line = lines.poll(5, TimeUnit.SECONDS)).equals("END")) {
                reply.add(line);
            }
        } catch (InterruptedException | NullPointerException e) {
            throw new IOException("No response from server");
        }
        String first = reply.isEmpty() ? "ERR|Empty response" : reply.get(0);
        boolean ok = first.startsWith("OK|");
        String message = first.length() > 4 ? first.substring(first.indexOf('|') + 1) : "";
        return new Response(ok, message, new ArrayList<>(reply.subList(Math.min(1, reply.size()), reply.size())));
    }

    public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
