package lostfound;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class Server {
    public static final int PORT = 5001;

    private final ItemRepository repo = new ItemRepository("data/lostfound.dat");
    private final List<ClientHandler> clients = new CopyOnWriteArrayList<>();
    private final ReportProcessor processor = new ReportProcessor(this);

    public ReportProcessor getProcessor() { return processor; }

    public void remove(ClientHandler h) { clients.remove(h); }

    /** Called by the background processor thread. */
    public void deliver(Event event) {
        for (ClientHandler c : clients) {
            if (c.getUser() == null) continue;
            if (event.getTarget() == null || event.getTarget().equals(c.getUser().getUsername())) {
                c.send("NOTIFY|" + event.getMessage());
            }
        }
    }

    /** Every 5 seconds: tells all users about found items that have just entered the donation list. */
    private void checkDonations() {
        try {
            while (true) {
                Thread.sleep(5000);
                for (Item item : repo.takeNewDonationItems()) {
                    processor.submit(new Event("New item in Donation Items: #" + item.getId() + " "
                        + item.getName() + " (" + item.getCategory() + ")", null));
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void start() throws IOException {
        Thread processorThread = new Thread(processor, "report-processor");
        processorThread.setDaemon(true);
        processorThread.start();

        // Items that are already in the donation list at start-up are not announced again.
        repo.takeNewDonationItems();
        Thread donationChecker = new Thread(this::checkDonations, "donation-checker");
        donationChecker.setDaemon(true);
        donationChecker.start();

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("[Server] Listening on port " + PORT);
            while (true) {
                Socket socket = serverSocket.accept();
                ClientHandler handler = new ClientHandler(socket, this, repo);
                clients.add(handler);
                new Thread(handler, "client-handler").start();
            }
        }
    }

    public static void main(String[] args) throws IOException {
        new Server().start();
    }
}
