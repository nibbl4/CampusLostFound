package lostfound;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** Background thread: takes new reports / claims from a queue and sends notifications. */
public class ReportProcessor implements Runnable {
    private final BlockingQueue<Event> queue = new LinkedBlockingQueue<>();
    private final Server server;

    public ReportProcessor(Server server) {
        this.server = server;
    }

    public void submit(Event event) {
        queue.add(event);
    }

    @Override
    public void run() {
        try {
            while (true) {
                Event event = queue.take();
                System.out.println("[Processor] " + event.getMessage());
                server.deliver(event);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
