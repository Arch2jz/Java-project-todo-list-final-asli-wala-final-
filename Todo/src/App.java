import com.mysql.cj.jdbc.MysqlDataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class App {

    static MysqlDataSource ds = new MysqlDataSource();
    static Scanner sc = new Scanner(System.in);

    // flag shared between main thread and reminder thread
    static volatile boolean running = true;
    static Thread reminderThread;

    public static void main(String[] args) {
        ds.setUser("root");
        ds.setPassword("Abcde@12345");
        ds.setURL("jdbc:mysql://localhost:3306/college");

        createTable();
        startReminder();

        while (true) {
            System.out.println("\n===== TODO LIST =====");
            System.out.println("1. Add task");  
            System.out.println("2. View pending tasks");
            System.out.println("3. View all tasks");
            System.out.println("4. Mark task as done");
            System.out.println("5. Delete task");
            System.out.println("6. Export tasks to file (background thread)");
            System.out.println("7. Exit");
            System.out.print("Choose: ");

            String choice = sc.nextLine().trim();

            switch (choice) {
                case "1" -> addTask();
                case "2" -> viewTasks(false);
                case "3" -> viewTasks(true);
                case "4" -> markDone();
                case "5" -> deleteTask();
                case "6" -> exportTasks();
                case "7" -> {
                    running = false;              // tell reminder thread to stop
                    reminderThread.interrupt();   // wake it up if it is sleeping
                    System.out.println("Bye!");
                    return;
                }
                default -> System.out.println("Invalid choice, try again.");
            }
        }
    }

    // ---------------- THREAD 1: reminder (daemon) ----------------

    static void startReminder() {
        reminderThread = new Thread(() -> {
            while (running) {
                try {
                    Thread.sleep(60000);   // wait 60 seconds
                } catch (InterruptedException e) {
                    return;                // exit was chosen
                }
                int count = countPending();
                if (count > 0) {
                    System.out.println("\n[Reminder] You have " + count + " pending task(s).");
                }
            }
        }, "reminder-thread");

        reminderThread.setDaemon(true);   // dies automatically when main ends
        reminderThread.start();
    }

    static int countPending() {
        String sql = "SELECT COUNT(*) FROM todos WHERE done = FALSE";

        try (Connection connection = ds.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            if (resultSet.next()) {
                return resultSet.getInt(1);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
        return 0;
    }

    // ---------------- THREAD 2: export (Runnable) ----------------

    static class ExportTask implements Runnable {
        @Override
        public void run() {
            List<String> lines = new ArrayList<>();
            String sql = "SELECT id, title, priority, done FROM todos ORDER BY id";

            try (Connection connection = ds.getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(sql)) {

                while (resultSet.next()) {
                    String status = resultSet.getBoolean("done") ? "[x]" : "[ ]";
                    lines.add(resultSet.getInt("id") + " " + status + " "
                            + resultSet.getString("title")
                            + " (priority " + resultSet.getInt("priority") + ")");
                }

            } catch (Exception e) {
                e.printStackTrace();
                return;
            }

            writeToFile(lines);
            System.out.println("\n[Export] " + lines.size() + " task(s) saved to tasks_export.txt");
        }
    }

    // synchronized so two export threads can't write the same file at once
    static synchronized void writeToFile(List<String> lines) {
        try (PrintWriter pw = new PrintWriter("tasks_export.txt")) {
            for (String line : lines) {
                pw.println(line);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    static void exportTasks() {
        Thread t = new Thread(new ExportTask(), "export-thread");
        t.start();
        System.out.println("Export started in background...");
    }

    // ---------------- original code ----------------

    static void createTable() {
        String sql = "CREATE TABLE IF NOT EXISTS todos ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, "
                + "title VARCHAR(255) NOT NULL, "
                + "priority INT NOT NULL DEFAULT 2, "
                + "done BOOLEAN NOT NULL DEFAULT FALSE, "
                + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)";

        try (Connection connection = ds.getConnection();
             Statement statement = connection.createStatement()) {

            statement.execute(sql);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    static void addTask() {
        System.out.print("Task title: ");
        String title = sc.nextLine().trim();
        if (title.isEmpty()) {
            System.out.println("Title cannot be empty.");
            return;
        }

        System.out.print("Priority (1=High, 2=Medium, 3=Low) [2]: ");
        String p = sc.nextLine().trim();
        int priority = 2;
        if (!p.isEmpty()) {
            try {
                priority = Integer.parseInt(p);
            } catch (NumberFormatException e) {
                System.out.println("Not a number, using Medium.");
            }
            if (priority < 1 || priority > 3) {
                System.out.println("Out of range, using Medium.");
                priority = 2;
            }
        }

        String sql = "INSERT INTO todos (title, priority) VALUES (?, ?)";

        try (Connection connection = ds.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {

            ps.setString(1, title);
            ps.setInt(2, priority);
            ps.executeUpdate();
            System.out.println("Task added!");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    static void viewTasks(boolean showAll) {
        String sql = "SELECT id, title, priority, done, created_at FROM todos "
                + (showAll ? "" : "WHERE done = FALSE ")
                + "ORDER BY done, priority, id";

        try (Connection connection = ds.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            System.out.println("\nID\tStatus\tPriority\tTitle\t\t\tCreated");
            System.out.println("------------------------------------------------------------");

            boolean any = false;
            while (resultSet.next()) {
                any = true;
                int id = resultSet.getInt("id");
                String title = resultSet.getString("title");
                int priority = resultSet.getInt("priority");
                boolean done = resultSet.getBoolean("done");
                String created = resultSet.getString("created_at");

                String pri = priority == 1 ? "High" : priority == 3 ? "Low" : "Medium";
                String status = done ? "[x]" : "[ ]";

                System.out.println(id + "\t" + status + "\t" + pri + "\t\t" + title + "\t\t" + created);
            }

            if (!any) {
                System.out.println("(no tasks)");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    static void markDone() {
        System.out.print("Enter task id to mark done: ");
        int id = readInt();
        if (id == -1) return;

        String sql = "UPDATE todos SET done = TRUE WHERE id = ?";

        try (Connection connection = ds.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {

            ps.setInt(1, id);
            int rows = ps.executeUpdate();
            System.out.println(rows > 0 ? "Marked as done!" : "No task with that id.");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    static void deleteTask() {
        System.out.print("Enter task id to delete: ");
        int id = readInt();
        if (id == -1) return;

        String sql = "DELETE FROM todos WHERE id = ?";

        try (Connection connection = ds.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {

            ps.setInt(1, id);
            int rows = ps.executeUpdate();
            System.out.println(rows > 0 ? "Deleted!" : "No task with that id.");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    static int readInt() {
        try {
            return Integer.parseInt(sc.nextLine().trim());
        } catch (NumberFormatException e) {
            System.out.println("Please enter a valid number.");
            return -1;
        }
    }
}