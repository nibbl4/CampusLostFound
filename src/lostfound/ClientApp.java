package lostfound;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.chart.PieChart;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** JavaFX client with six screens: Login, Dashboard, Report, Search, Item Details, Donation Items. */
public class ClientApp extends Application {

    /** One row of the search table. */
    public static class Row {
        private final int id;
        private final String type, name, category, location, status;

        public Row(int id, String type, String name, String category, String location, String status) {
            this.id = id; this.type = type; this.name = name;
            this.category = category; this.location = location; this.status = status;
        }
        public int getId() { return id; }
        public String getType() { return type; }
        public String getName() { return name; }
        public String getCategory() { return category; }
        public String getLocation() { return location; }
        public String getStatus() { return status; }
    }

    private static final String[] CATEGORIES =
        {"Electronics", "Wallet", "Keys", "Clothing", "Books", "Bags", "Cards", "Other"};

    private Stage stage;
    private ServerConnection connection;
    private String username;
    private final ObservableList<String> notifications = FXCollections.observableArrayList();
    private Runnable onNotification = () -> { };

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage primaryStage) {
        stage = primaryStage;
        stage.setTitle("Campus Lost and Found");
        showLogin();
        stage.show();
    }

    @Override
    public void stop() {
        if (connection != null) connection.close();
    }

    // ---------- helpers ----------

    private void setScreen(VBox root) {
        onNotification = () -> { };
        root.setPadding(new Insets(20));
        root.setSpacing(10);
        stage.setScene(new Scene(root, 760, 560));
    }

    private Label title(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        return l;
    }

    private void error(String msg) {
        new Alert(Alert.AlertType.ERROR, msg).showAndWait();
    }

    private void info(String msg) {
        new Alert(Alert.AlertType.INFORMATION, msg).showAndWait();
    }

    /** Runs a network call on a background thread and gives the result back on the JavaFX thread. */
    private void async(Callable<ServerConnection.Response> call, Consumer<ServerConnection.Response> done) {
        Thread t = new Thread(() -> {
            try {
                ServerConnection.Response r = call.call();
                Platform.runLater(() -> done.accept(r));
            } catch (Exception e) {
                Platform.runLater(() -> error("Connection problem: " + e.getMessage()));
            }
        }, "network-request");
        t.setDaemon(true);
        t.start();
    }

    // ---------- screen 1: login ----------

    private void showLogin() {
        TextField host = new TextField("localhost");
        TextField user = new TextField();
        PasswordField password = new PasswordField();
        Button connect = new Button("Connect");
        connect.setDefaultButton(true);
        connect.setOnAction(e -> {
            if (user.getText().trim().isEmpty()) { error("Enter a username"); return; }
            if (password.getText().isEmpty()) { error("Enter a password"); return; }
            String pass = password.getText();
            String address = host.getText().trim();
            username = user.getText().trim();
            // opening the socket can take time, so it runs on a background thread, not the JavaFX thread
            async(() -> {
                connection = new ServerConnection(address, Server.PORT, msg -> Platform.runLater(() -> {
                    notifications.add(0, msg);
                    onNotification.run();
                }));
                return connection.request("LOGIN", username, pass);
            }, r -> {
                if (r.isOk()) showDashboard();
                else { connection.close(); error(r.getMessage()); }
            });
        });
        VBox root = new VBox(title("Campus Lost and Found"), new Label("Server address"), host,
                new Label("Username"), user,
                new Label("Password (the first login with a new username sets it)"), password, connect);
        root.setMaxWidth(400);
        root.setAlignment(Pos.CENTER_LEFT);
        setScreen(root);
    }

    // ---------- screen 2: dashboard ----------

    private void showDashboard() {
        PieChart chart = new PieChart();
        chart.setTitle("Items by status");
        chart.setLegendVisible(true);
        Runnable refresh = () -> async(() -> connection.request("SEARCH", "", ""), r -> {
            int lost = 0, found = 0, returned = 0, donated = 0;
            for (Row row : parseRows(r)) {
                if (row.getStatus().equals("LOST")) lost++;
                else if (row.getStatus().equals("FOUND")) found++;
                else if (row.getStatus().equals("DONATED")) donated++;
                else returned++;
            }
            ObservableList<PieChart.Data> data = FXCollections.observableArrayList();
            if (lost > 0) data.add(new PieChart.Data("Lost (" + lost + ")", lost));
            if (found > 0) data.add(new PieChart.Data("Found (" + found + ")", found));
            if (returned > 0) data.add(new PieChart.Data("Returned (" + returned + ")", returned));
            if (donated > 0) data.add(new PieChart.Data("Donated (" + donated + ")", donated));
            chart.setData(data);
        });

        Button lost = new Button("Report Lost Item");
        Button found = new Button("Register Found Item");
        Button search = new Button("Search Items");
        Button donations = new Button("Donation Items");
        Button logout = new Button("Logout");
        lost.setOnAction(e -> showReport(true));
        found.setOnAction(e -> showReport(false));
        search.setOnAction(e -> showSearch());
        donations.setOnAction(e -> showDonations());
        logout.setOnAction(e -> { connection.close(); notifications.clear(); showLogin(); });

        ListView<String> notificationList = new ListView<>(notifications);
        notificationList.setPrefHeight(120);

        VBox root = new VBox(title("Welcome, " + username), new HBox(10, lost, found, search, donations, logout),
                chart, new Label("Notifications"), notificationList);
        setScreen(root);
        onNotification = refresh;
        refresh.run();
    }

    private List<Row> parseRows(ServerConnection.Response r) {
        List<Row> rows = new ArrayList<>();
        for (String line : r.getData()) {
            String[] f = line.split("\\|", -1);
            if (f[0].equals("ROW") && f.length >= 7) {
                rows.add(new Row(Integer.parseInt(f[1]), f[2], f[3], f[4], f[5], f[6]));
            }
        }
        return rows;
    }

    // ---------- screen 3: report lost / register found ----------

    private void showReport(boolean lost) {
        TextField name = new TextField();
        ComboBox<String> category = new ComboBox<>(FXCollections.observableArrayList(CATEGORIES));
        category.setEditable(true);
        TextArea description = new TextArea();
        description.setPrefRowCount(4);
        TextField location = new TextField();
        Button submit = new Button("Submit");
        Button back = new Button("Back");
        submit.setOnAction(e -> async(() -> connection.request(lost ? "REPORT_LOST" : "REGISTER_FOUND",
                name.getText(), category.getEditor().getText(), description.getText(), location.getText()), r -> {
            if (r.isOk()) { info(r.getMessage()); showDashboard(); } else error(r.getMessage());
        }));
        back.setOnAction(e -> showDashboard());

        VBox root = new VBox(title(lost ? "Report Lost Item" : "Register Found Item"),
                new Label("Item name"), name, new Label("Category"), category,
                new Label("Description"), description,
                new Label(lost ? "Where was it lost?" : "Where was it found?"), location,
                new HBox(10, submit, back));
        setScreen(root);
    }

    // ---------- screen 4: search ----------

    private void showSearch() {
        TextField name = new TextField();
        name.setPromptText("Item name (empty = any)");
        TextField category = new TextField();
        category.setPromptText("Category (empty = any)");
        Button search = new Button("Search");
        Button back = new Button("Back");

        TableView<Row> table = new TableView<>();
        table.getColumns().add(column("ID", "id", 50));
        table.getColumns().add(column("Type", "type", 100));
        table.getColumns().add(column("Name", "name", 150));
        table.getColumns().add(column("Category", "category", 110));
        table.getColumns().add(column("Location", "location", 170));
        table.getColumns().add(column("Status", "status", 90));

        Button details = new Button("View Details");
        Runnable doSearch = () -> async(() -> connection.request("SEARCH", name.getText(), category.getText()),
                r -> table.setItems(FXCollections.observableArrayList(parseRows(r))));
        search.setOnAction(e -> doSearch.run());
        details.setOnAction(e -> {
            Row selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) error("Select an item first"); else showDetails(selected.getId());
        });
        back.setOnAction(e -> showDashboard());

        VBox root = new VBox(title("Search Items"), new HBox(10, name, category, search), table,
                new HBox(10, details, back));
        setScreen(root);
        doSearch.run();
    }

    private TableColumn<Row, Object> column(String header, String property, int width) {
        TableColumn<Row, Object> c = new TableColumn<>(header);
        c.setCellValueFactory(new PropertyValueFactory<>(property));
        c.setPrefWidth(width);
        return c;
    }

    // ---------- screen 6: donation items ----------

    private void showDonations() {
        TableView<Row> table = new TableView<>();
        table.getColumns().add(column("ID", "id", 50));
        table.getColumns().add(column("Name", "name", 180));
        table.getColumns().add(column("Category", "category", 120));
        table.getColumns().add(column("Found at", "location", 200));
        table.setPlaceholder(new Label("No items in the donation list"));

        Label count = new Label();
        Button take = new Button("Take Selected Item");
        Button refresh = new Button("Refresh");
        Button back = new Button("Back");

        Runnable load = () -> async(() -> connection.request("DONATIONS"), r -> {
            table.setItems(FXCollections.observableArrayList(parseRows(r)));
            count.setText(r.getMessage());
        });
        take.setOnAction(e -> {
            Row selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { error("Select an item first"); return; }
            async(() -> connection.request("TAKE", String.valueOf(selected.getId())), r -> {
                if (r.isOk()) info(r.getMessage()); else error(r.getMessage());
                load.run();
            });
        });
        refresh.setOnAction(e -> load.run());
        back.setOnAction(e -> showDashboard());

        VBox root = new VBox(title("Donation Items"),
                new Label("Found items whose owner did not come forward within the waiting period (5 years by law; 3 minutes in this demo)."),
                new Label("Anyone in need can take one. First come, first served."),
                count, table, new HBox(10, take, refresh, back));
        setScreen(root);
        onNotification = load;   // when another user takes an item, this list updates by itself
        load.run();
    }

    // ---------- screen 5: item details ----------

    private void showDetails(int id) {
        Label details = new Label("Loading...");
        ComboBox<String> status = new ComboBox<>(FXCollections.observableArrayList("LOST", "FOUND", "RETURNED"));
        status.getSelectionModel().select(0);
        Button update = new Button("Update Status");
        TextArea claim = new TextArea();
        claim.setPromptText("Describe how you can prove this item is yours");
        claim.setPrefRowCount(3);
        Button submitClaim = new Button("Submit Ownership Claim");
        Button back = new Button("Back");

        Runnable load = () -> async(() -> connection.request("DETAILS", String.valueOf(id)), r -> {
            if (!r.isOk()) { error(r.getMessage()); return; }
            details.setText(String.join("\n", r.getData()));
            for (String line : r.getData()) {
                if (line.startsWith("Status: ")) status.setValue(line.substring(8));
            }
        });
        update.setOnAction(e -> async(() -> connection.request("UPDATE_STATUS", String.valueOf(id),
                status.getValue()), r -> {
            if (r.isOk()) { info(r.getMessage()); load.run(); } else error(r.getMessage());
        }));
        submitClaim.setOnAction(e -> async(() -> connection.request("CLAIM", String.valueOf(id),
                claim.getText()), r -> {
            if (r.isOk()) { info(r.getMessage()); claim.clear(); } else error(r.getMessage());
        }));
        back.setOnAction(e -> showSearch());

        // The details can get long (many claims), so they scroll inside a fixed-height box.
        ScrollPane detailsBox = new ScrollPane(details);
        detailsBox.setFitToWidth(true);
        detailsBox.setPrefHeight(200);

        VBox root = new VBox(title("Item Details"), detailsBox,
                new Label("Change status (reporter only; RETURNED is final)"), new HBox(10, status, update),
                new Label("Ownership claim (FOUND items only)"), claim, submitClaim, back);
        setScreen(root);
        load.run();
    }
}
