import java.awt.Desktop;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

// ==========================================
// 1. ANSI COLOR & ASCII ANALYTICS UTILITY
// ==========================================

class ConsoleUI {
    public static final String RESET  = "\u001B[0m";
    public static final String BOLD   = "\u001B[1m";
    public static final String RED    = "\u001B[31m";
    public static final String GREEN  = "\u001B[32m";
    public static final String YELLOW = "\u001B[33m";
    public static final String CYAN   = "\u001B[36m";

    public static String colorStatus(String status, int width) {
        String padded = String.format("%-" + width + "s", status);
        return switch (status.toUpperCase()) {
            case "ELIGIBLE", "PRESENT", "SUBMITTED" -> GREEN + padded + RESET;
            case "LATE", "NEW" -> YELLOW + padded + RESET;
            case "SHORTAGE", "ABSENT", "PENDING" -> RED + padded + RESET;
            default -> padded;
        };
    }

    public static String renderAsciiBar(double percentage, int width) {
        int filled = (int) Math.round((percentage / 100.0) * width);
        filled = Math.max(0, Math.min(width, filled));
        String color = percentage >= 75.0 ? GREEN : (percentage >= 50.0 ? YELLOW : RED);
        return "[" + color + "#".repeat(filled) + RESET + "-".repeat(width - filled) + "]";
    }
}

// ==========================================
// 2. DATA MODELS & UNDO STACK SNAPSHOT
// ==========================================

class User {
    String username;
    String password;
    String role;   // "STAFF" or "STUDENT"
    String rollNo; // null for STAFF, student's rollNo for STUDENT

    public User(String username, String password, String role, String rollNo) {
        this.username = username;
        this.password = password;
        this.role = role;
        this.rollNo = rollNo;
    }
}

class Assignment {
    String title;
    String status; // SUBMITTED, LATE, PENDING
    double score;

    public Assignment(String title, String status, double score) {
        this.title = title;
        this.status = status.toUpperCase();
        this.score = score;
    }
}

class Student {
    String rollNo;
    String name;
    Map<String, Boolean> attendanceLog = new LinkedHashMap<>();
    List<Assignment> assignments = new ArrayList<>();

    public Student(String rollNo, String name) {
        this.rollNo = rollNo;
        this.name = name;
    }

    public int getTotalClasses() {
        return attendanceLog.size();
    }

    public int getAttendedClasses() {
        return (int) attendanceLog.values().stream().filter(p -> p).count();
    }

    // Standard Attendance Formula: (Classes Attended / Total Classes) * 100
    public double getAttendancePercentage() {
        int total = getTotalClasses();
        if (total == 0) return 0.0;
        return (getAttendedClasses() * 100.0) / total;
    }

    public String getAttendanceStatus() {
        if (getTotalClasses() == 0) return "NEW";
        return getAttendancePercentage() >= 75.0 ? "ELIGIBLE" : "SHORTAGE";
    }

    // Calculates classes needed to reach 75% OR classes that can be safely missed
    public String getAttendanceAdvice() {
        int p = getAttendedClasses();
        int t = getTotalClasses();
        if (t == 0) return "No classes conducted yet.";

        if (getAttendancePercentage() < 75.0) {
            int needed = (int) Math.ceil(3.0 * t - 4.0 * p);
            return "Need to attend next " + needed + " class(es) continuously to reach 75%.";
        } else {
            int canSkip = (int) Math.floor((4.0 * p - 3.0 * t) / 3.0);
            return canSkip > 0
                    ? "Safe! Can miss up to " + canSkip + " class(es) and stay >= 75%."
                    : "On the border (75%). Do not miss the next class.";
        }
    }

    public long getSubmittedCount() {
        return assignments.stream()
                .filter(a -> a.status.equals("SUBMITTED") || a.status.equals("LATE"))
                .count();
    }

    public double getAverageAssignmentScore() {
        if (assignments.isEmpty()) return 0.0;
        double total = 0;
        for (Assignment a : assignments) total += a.score;
        return total / assignments.size();
    }
}

class AttendanceBatchAction {
    final String date;
    final Map<String, Boolean> previousStates = new HashMap<>();

    public AttendanceBatchAction(String date) {
        this.date = date;
    }
}

// ==========================================
// 3. MYSQL DATABASE MANAGER (JDBC)
// ==========================================

class DatabaseManager {
    private static final String DB_URL  = "jdbc:mysql://localhost:3306/attendance_tracker";
    private static final String DB_USER = "root";
    private static final String DB_PASS = "your_mysql_password"; // <-- Change this to your MySQL password

    public static Connection connect() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
    }

    public static void initializeDatabase() {
        try (Connection conn = connect()) {
            System.out.println(ConsoleUI.GREEN + "Connected to MySQL database successfully." + ConsoleUI.RESET);
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "MySQL Connection Error: " + e.getMessage() + ConsoleUI.RESET);
            System.out.println("Check that MySQL Server is running, DB_PASS is correct, and mysql-connector-j JAR is added.");
            System.exit(1);
        }
    }

    public static User authenticate(String username, String password) {
        String sql = "SELECT username, role, roll_no FROM users WHERE username = ? AND password = ?";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, password);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return new User(
                        rs.getString("username"),
                        password,
                        rs.getString("role"),
                        rs.getString("roll_no")
                );
            }
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "Login DB Error: " + e.getMessage() + ConsoleUI.RESET);
        }
        return null;
    }

    public static boolean addStudentWithLogin(String rollNo, String name, String password) {
        String studentSql = "INSERT INTO students (roll_no, name) VALUES (?, ?)";
        String userSql = "INSERT INTO users (username, password, role, roll_no) VALUES (?, ?, 'STUDENT', ?)";
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps1 = conn.prepareStatement(studentSql);
                 PreparedStatement ps2 = conn.prepareStatement(userSql)) {
                ps1.setString(1, rollNo);
                ps1.setString(2, name);
                ps1.executeUpdate();

                ps2.setString(1, rollNo);
                ps2.setString(2, password);
                ps2.setString(3, rollNo);
                ps2.executeUpdate();

                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                return false;
            }
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "Error adding student: " + e.getMessage() + ConsoleUI.RESET);
            return false;
        }
    }

    public static void saveAttendance(String rollNo, String date, boolean isPresent) {
        String sql = "INSERT INTO attendance (roll_no, date, is_present) VALUES (?, ?, ?) "
                   + "ON DUPLICATE KEY UPDATE is_present = VALUES(is_present)";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, rollNo);
            ps.setDate(2, java.sql.Date.valueOf(date));
            ps.setBoolean(3, isPresent);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "Error saving attendance: " + e.getMessage() + ConsoleUI.RESET);
        }
    }

    public static void deleteAttendance(String rollNo, String date) {
        String sql = "DELETE FROM attendance WHERE roll_no = ? AND date = ?";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, rollNo);
            ps.setDate(2, java.sql.Date.valueOf(date));
            ps.executeUpdate();
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "Error undoing attendance: " + e.getMessage() + ConsoleUI.RESET);
        }
    }

    public static void saveAssignment(String rollNo, String title, String status, double score) {
        String sql = "INSERT INTO assignments (roll_no, title, status, score) VALUES (?, ?, ?, ?)";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, rollNo);
            ps.setString(2, title);
            ps.setString(3, status.toUpperCase());
            ps.setDouble(4, score);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "Error saving assignment: " + e.getMessage() + ConsoleUI.RESET);
        }
    }

    public static Map<String, Student> loadAllStudents() {
        Map<String, Student> map = new LinkedHashMap<>();
        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT roll_no, name FROM students ORDER BY roll_no");
            while (rs.next()) {
                String roll = rs.getString("roll_no");
                map.put(roll, new Student(roll, rs.getString("name")));
            }

            rs = stmt.executeQuery("SELECT roll_no, date, is_present FROM attendance ORDER BY date");
            while (rs.next()) {
                Student s = map.get(rs.getString("roll_no"));
                if (s != null) {
                    s.attendanceLog.put(rs.getDate("date").toString(), rs.getBoolean("is_present"));
                }
            }

            rs = stmt.executeQuery("SELECT roll_no, title, status, score FROM assignments ORDER BY id");
            while (rs.next()) {
                Student s = map.get(rs.getString("roll_no"));
                if (s != null) {
                    s.assignments.add(new Assignment(
                            rs.getString("title"), rs.getString("status"), rs.getDouble("score")));
                }
            }
        } catch (SQLException e) {
            System.out.println(ConsoleUI.RED + "Error loading students: " + e.getMessage() + ConsoleUI.RESET);
        }
        return map;
    }

    public static Student loadSingleStudent(String rollNo) {
        return loadAllStudents().get(rollNo);
    }
}

// ==========================================
// 4. BUILT-IN ZERO-DEPENDENCY PDF GENERATOR
// ==========================================

class SimplePdfWriter {
    private final StringBuilder contentStream = new StringBuilder();
    private int currentY = 750;

    public void addTitle(String text) {
        contentStream.append("BT /F2 14 Tf 40 ").append(currentY).append(" Td (")
                     .append(escapePdfText(text)).append(") Tj ET\n");
        currentY -= 22;
    }

    public void addSubtitle(String text) {
        contentStream.append("BT /F1 10 Tf 40 ").append(currentY).append(" Td (")
                     .append(escapePdfText(text)).append(") Tj ET\n");
        currentY -= 16;
    }

    public void addSectionHeader(String text) {
        currentY -= 6;
        contentStream.append("BT /F2 11 Tf 40 ").append(currentY).append(" Td (")
                     .append(escapePdfText(text)).append(") Tj ET\n");
        currentY -= 16;
    }

    public void addLineSeparator() {
        contentStream.append("40 ").append(currentY + 5).append(" m 572 ")
                     .append(currentY + 5).append(" l S\n");
        currentY -= 15;
    }

    public void addMonospaceRow(String text, boolean bold) {
        String font = bold ? "/F2" : "/F1";
        contentStream.append("BT ").append(font).append(" 9 Tf 40 ").append(currentY)
                     .append(" Td (").append(escapePdfText(text)).append(") Tj ET\n");
        currentY -= 14;
    }

    private String escapePdfText(String text) {
        return text.replace("\\", "\\\\")
                   .replace("(", "\\(")
                   .replace(")", "\\)");
    }

    public void saveToFile(String filename) throws IOException {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();

        write(pdf, "%PDF-1.4\n");
        offsets.add(pdf.size());
        write(pdf, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets.add(pdf.size());
        write(pdf, "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets.add(pdf.size());
        write(pdf, "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                + "/Contents 4 0 R /Resources << /Font << /F1 5 0 R /F2 6 0 R >> >> >>\nendobj\n");

        byte[] streamBytes = contentStream.toString().getBytes(StandardCharsets.ISO_8859_1);
        offsets.add(pdf.size());
        write(pdf, "4 0 obj\n<< /Length " + streamBytes.length + " >>\nstream\n");
        pdf.write(streamBytes);
        write(pdf, "\nendstream\nendobj\n");

        offsets.add(pdf.size());
        write(pdf, "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>\nendobj\n");
        offsets.add(pdf.size());
        write(pdf, "6 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Courier-Bold >>\nendobj\n");

        int xrefStart = pdf.size();
        write(pdf, "xref\n0 " + (offsets.size() + 1) + "\n");
        write(pdf, "0000000000 65535 f \n");
        for (int offset : offsets) {
            write(pdf, String.format("%010d 00000 n \n", offset));
        }
        write(pdf, "trailer\n<< /Size " + (offsets.size() + 1) + " /Root 1 0 R >>\n");
        write(pdf, "startxref\n" + xrefStart + "\n%%EOF\n");

        try (FileOutputStream fos = new FileOutputStream(filename)) {
            pdf.writeTo(fos);
        }
    }

    private void write(ByteArrayOutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.ISO_8859_1));
    }
}

// ==========================================
// 5. MAIN APPLICATION (LOGIN & PORTALS)
// ==========================================

public class AttendanceAssignmentTracker {
    private static final Stack<AttendanceBatchAction> undoStack = new Stack<>();
    private static final Scanner scanner = new Scanner(System.in);

    public static void main(String[] args) {
        DatabaseManager.initializeDatabase();

        while (true) {
            System.out.println("\n" + ConsoleUI.CYAN + ConsoleUI.BOLD
                    + "====================================================" + ConsoleUI.RESET);
            System.out.println(ConsoleUI.CYAN + ConsoleUI.BOLD
                    + "  AUTOMATED ATTENDANCE & ASSIGNMENT TRACKER (MySQL)" + ConsoleUI.RESET);
            System.out.println(ConsoleUI.CYAN + ConsoleUI.BOLD
                    + "====================================================" + ConsoleUI.RESET);
            System.out.println("1. Login (Staff / Student)");
            System.out.println("2. Exit");
            System.out.print("Select an option (1-2): ");

            String choice = scanner.nextLine().trim();
            if (choice.equals("1")) {
                handleLogin();
            } else if (choice.equals("2")) {
                System.out.println(ConsoleUI.GREEN + "Exiting tracker. Goodbye!" + ConsoleUI.RESET);
                return;
            } else {
                System.out.println(ConsoleUI.RED + "Invalid option." + ConsoleUI.RESET);
            }
        }
    }

    private static void handleLogin() {
        System.out.print("Enter Username (Staff: admin | Student: Roll No): ");
        String username = scanner.nextLine().trim();
        System.out.print("Enter Password: ");
        String password = scanner.nextLine().trim();

        User user = DatabaseManager.authenticate(username, password);
        if (user == null) {
            user = DatabaseManager.authenticate(username.toUpperCase(), password);
        }

        if (user == null) {
            System.out.println(ConsoleUI.RED + "Invalid username or password." + ConsoleUI.RESET);
            return;
        }

        System.out.println(ConsoleUI.GREEN + "Login successful! Welcome, " + user.username
                + " [" + user.role + "]" + ConsoleUI.RESET);

        if (user.role.equals("STAFF")) {
            staffMenu();
        } else {
            studentMenu(user.rollNo);
        }
    }

    // ------------------------------------------
    // STAFF PORTAL
    // ------------------------------------------
    private static void staffMenu() {
        while (true) {
            System.out.println("\n" + ConsoleUI.CYAN + ConsoleUI.BOLD
                    + "---------------- STAFF PORTAL ----------------" + ConsoleUI.RESET);
            System.out.println("1. Add New Student (Creates Student Login)");
            System.out.println("2. Mark Attendance (All Students)");
            System.out.println("3. Undo Last Attendance Entry "
                    + ConsoleUI.YELLOW + "[Undo Stack: " + undoStack.size() + "]" + ConsoleUI.RESET);
            System.out.println("4. Record Assignment Submission");
            System.out.println("5. View Class Summary & ASCII Analytics");
            System.out.println("6. View Individual Student Details");
            System.out.println("7. Generate PDF Report (Save to Desktop)");
            System.out.println("8. Logout");
            System.out.print("Select an option (1-8): ");

            String choice = scanner.nextLine().trim();
            switch (choice) {
                case "1" -> addStudent();
                case "2" -> markAttendanceForAll();
                case "3" -> undoLastAttendance();
                case "4" -> recordAssignment();
                case "5" -> displaySummaryAndAnalytics();
                case "6" -> {
                    System.out.print("Enter Student Roll Number: ");
                    viewStudentDetails(scanner.nextLine().trim().toUpperCase());
                }
                case "7" -> generatePdfReport();
                case "8" -> {
                    System.out.println(ConsoleUI.YELLOW + "Logged out from Staff Portal." + ConsoleUI.RESET);
                    return;
                }
                default -> System.out.println(ConsoleUI.RED + "Invalid option. Enter 1-8." + ConsoleUI.RESET);
            }
        }
    }

    // ------------------------------------------
    // STUDENT PORTAL
    // ------------------------------------------
    private static void studentMenu(String rollNo) {
        while (true) {
            System.out.println("\n" + ConsoleUI.CYAN + ConsoleUI.BOLD
                    + "--------------- STUDENT PORTAL ---------------" + ConsoleUI.RESET);
            System.out.println("1. View My Attendance & 75% Eligibility Calculator");
            System.out.println("2. View My Assignments & Average Score");
            System.out.println("3. Logout");
            System.out.print("Select an option (1-3): ");

            String choice = scanner.nextLine().trim();
            switch (choice) {
                case "1" -> viewStudentDetails(rollNo);
                case "2" -> viewStudentAssignmentsOnly(rollNo);
                case "3" -> {
                    System.out.println(ConsoleUI.YELLOW + "Logged out from Student Portal." + ConsoleUI.RESET);
                    return;
                }
                default -> System.out.println(ConsoleUI.RED + "Invalid option. Enter 1-3." + ConsoleUI.RESET);
            }
        }
    }

    // ------------------------------------------
    // CORE FEATURES
    // ------------------------------------------
    private static void addStudent() {
        System.out.print("Enter Roll Number (e.g., CS104): ");
        String rollNo = scanner.nextLine().trim().toUpperCase();
        if (rollNo.isEmpty()) {
            System.out.println(ConsoleUI.RED + "Roll number cannot be empty." + ConsoleUI.RESET);
            return;
        }
        System.out.print("Enter Student Name: ");
        String name = scanner.nextLine().trim();
        if (name.isEmpty()) {
            System.out.println(ConsoleUI.RED + "Student name cannot be empty." + ConsoleUI.RESET);
            return;
        }
        System.out.print("Set Student Login Password [Press Enter for default '1234']: ");
        String pass = scanner.nextLine().trim();
        if (pass.isEmpty()) pass = "1234";

        if (DatabaseManager.addStudentWithLogin(rollNo, name, pass)) {
            System.out.println(ConsoleUI.GREEN + "Added student: " + name + " (" + rollNo
                    + ") | Login created & saved to MySQL." + ConsoleUI.RESET);
        } else {
            System.out.println(ConsoleUI.YELLOW + "Student with Roll No " + rollNo + " already exists." + ConsoleUI.RESET);
        }
    }

    private static void markAttendanceForAll() {
        Map<String, Student> students = DatabaseManager.loadAllStudents();
        if (students.isEmpty()) {
            System.out.println(ConsoleUI.YELLOW + "No students registered." + ConsoleUI.RESET);
            return;
        }

        String today = LocalDate.now().toString();
        System.out.print("Enter Date (YYYY-MM-DD) [Press Enter for " + today + "]: ");
        String date = scanner.nextLine().trim();
        if (date.isEmpty()) date = today;

        // Validate date format before pushing to DB
        try {
            java.sql.Date.valueOf(date);
        } catch (IllegalArgumentException e) {
            System.out.println(ConsoleUI.RED + "Invalid date format. Please use YYYY-MM-DD." + ConsoleUI.RESET);
            return;
        }

        AttendanceBatchAction snapshot = new AttendanceBatchAction(date);

        System.out.println("Mark attendance (P = Present, A = Absent):");
        for (Student s : students.values()) {
            snapshot.previousStates.put(s.rollNo, s.attendanceLog.get(date));

            while (true) {
                System.out.print("  " + s.rollNo + " - " + s.name + " (P/A): ");
                String input = scanner.nextLine().trim().toUpperCase();
                if (input.equals("P") || input.equals("PRESENT")) {
                    DatabaseManager.saveAttendance(s.rollNo, date, true);
                    break;
                } else if (input.equals("A") || input.equals("ABSENT")) {
                    DatabaseManager.saveAttendance(s.rollNo, date, false);
                    break;
                } else {
                    System.out.println(ConsoleUI.RED + "  Invalid input. Enter P or A." + ConsoleUI.RESET);
                }
            }
        }

        undoStack.push(snapshot);
        System.out.println(ConsoleUI.GREEN + "Attendance saved to MySQL for " + date
                + " (Pushed to Undo Stack)." + ConsoleUI.RESET);
    }

    private static void undoLastAttendance() {
        if (undoStack.isEmpty()) {
            System.out.println(ConsoleUI.YELLOW + "Nothing to undo. Undo stack is empty." + ConsoleUI.RESET);
            return;
        }

        AttendanceBatchAction lastAction = undoStack.pop();
        for (Map.Entry<String, Boolean> entry : lastAction.previousStates.entrySet()) {
            if (entry.getValue() == null) {
                DatabaseManager.deleteAttendance(entry.getKey(), lastAction.date);
            } else {
                DatabaseManager.saveAttendance(entry.getKey(), lastAction.date, entry.getValue());
            }
        }
        System.out.println(ConsoleUI.GREEN + "Successfully undid MySQL attendance entry for date: "
                + lastAction.date + ConsoleUI.RESET);
    }

    private static void recordAssignment() {
        System.out.print("Enter Student Roll Number: ");
        String rollNo = scanner.nextLine().trim().toUpperCase();
        Student s = DatabaseManager.loadSingleStudent(rollNo);
        if (s == null) {
            System.out.println(ConsoleUI.RED + "Student not found." + ConsoleUI.RESET);
            return;
        }

        System.out.print("Enter Assignment Title: ");
        String title = scanner.nextLine().trim();
        if (title.isEmpty()) {
            System.out.println(ConsoleUI.RED + "Title cannot be empty." + ConsoleUI.RESET);
            return;
        }

        String status;
        while (true) {
            System.out.print("Enter Status (SUBMITTED / LATE / PENDING): ");
            status = scanner.nextLine().trim().toUpperCase();
            if (status.equals("SUBMITTED") || status.equals("LATE") || status.equals("PENDING")) break;
            System.out.println(ConsoleUI.RED + "Invalid status." + ConsoleUI.RESET);
        }

        double score = 0.0;
        if (!status.equals("PENDING")) {
            while (true) {
                System.out.print("Enter Score (0 - 100): ");
                try {
                    score = Double.parseDouble(scanner.nextLine().trim());
                    if (score >= 0 && score <= 100) break;
                    System.out.println(ConsoleUI.RED + "Score must be between 0 and 100." + ConsoleUI.RESET);
                } catch (NumberFormatException e) {
                    System.out.println(ConsoleUI.RED + "Invalid number." + ConsoleUI.RESET);
                }
            }
        }

        DatabaseManager.saveAssignment(rollNo, title, status, score);
        System.out.println(ConsoleUI.GREEN + "Assignment saved to MySQL for " + s.name + "." + ConsoleUI.RESET);
    }

    private static void displaySummaryAndAnalytics() {
        Map<String, Student> students = DatabaseManager.loadAllStudents();
        if (students.isEmpty()) {
            System.out.println(ConsoleUI.YELLOW + "No students registered." + ConsoleUI.RESET);
            return;
        }

        System.out.println("\n---------------------------------------------------------------------------------------------------");
        System.out.printf(ConsoleUI.CYAN + ConsoleUI.BOLD
                + "%-8s %-18s %-8s %-14s %-9s %-10s %-10s %-9s%n" + ConsoleUI.RESET,
                "ROLL NO", "NAME", "CLASSES", "ATTEND BAR", "ATTEND %", "STATUS", "SUBMITTED", "AVG SCORE");
        System.out.println("---------------------------------------------------------------------------------------------------");

        double totalAtt = 0, totalScore = 0;
        int activeAttCount = 0;
        int defaulters = 0;

        for (Student s : students.values()) {
            double att = s.getAttendancePercentage();
            double avg = s.getAverageAssignmentScore();
            totalScore += avg;

            if (s.getTotalClasses() > 0) {
                totalAtt += att;
                activeAttCount++;
                if (att < 75.0) defaulters++;
            }

            System.out.printf("%-8s %-18s %2d/%-5d %s  %6.1f%%   %s %d/%-8d %6.1f%n",
                    s.rollNo,
                    truncate(s.name, 18),
                    s.getAttendedClasses(),
                    s.getTotalClasses(),
                    ConsoleUI.renderAsciiBar(att, 10),
                    att,
                    ConsoleUI.colorStatus(s.getAttendanceStatus(), 10),
                    s.getSubmittedCount(),
                    s.assignments.size(),
                    avg);
        }
        System.out.println("---------------------------------------------------------------------------------------------------");

        double classAvgAtt = activeAttCount == 0 ? 0.0 : totalAtt / activeAttCount;
        double classAvgScore = totalScore / students.size();

        System.out.println(ConsoleUI.CYAN + ConsoleUI.BOLD + "\n  CLASS ASCII ANALYTICS" + ConsoleUI.RESET);
        System.out.printf("  Avg Attendance : %s %.1f%%%n", ConsoleUI.renderAsciiBar(classAvgAtt, 20), classAvgAtt);
        System.out.printf("  Avg Score      : %s %.1f / 100%n", ConsoleUI.renderAsciiBar(classAvgScore, 20), classAvgScore);
        System.out.println("  Defaulters     : " + (defaulters > 0 ? ConsoleUI.RED : ConsoleUI.GREEN)
                + defaulters + " student(s) below 75% threshold" + ConsoleUI.RESET);
    }

    private static void viewStudentDetails(String rollNo) {
        Student s = DatabaseManager.loadSingleStudent(rollNo);
        if (s == null) {
            System.out.println(ConsoleUI.RED + "Student not found." + ConsoleUI.RESET);
            return;
        }

        System.out.println("\n" + ConsoleUI.CYAN + "====================================================" + ConsoleUI.RESET);
        System.out.println(ConsoleUI.BOLD + "Student: " + s.name + " (" + s.rollNo + ")" + ConsoleUI.RESET);
        System.out.printf("Formula: (%d Attended / %d Total) x 100 = %.1f%%%n",
                s.getAttendedClasses(), s.getTotalClasses(), s.getAttendancePercentage());
        System.out.printf("Progress: %s [%s]%n",
                ConsoleUI.renderAsciiBar(s.getAttendancePercentage(), 15),
                ConsoleUI.colorStatus(s.getAttendanceStatus(), 8).trim());
        System.out.println(ConsoleUI.YELLOW + "Status Insight: " + s.getAttendanceAdvice() + ConsoleUI.RESET);
        System.out.println("----------------------------------------------------");
        System.out.println("Attendance History:");
        if (s.attendanceLog.isEmpty()) {
            System.out.println("  No attendance records yet.");
        } else {
            s.attendanceLog.forEach((date, present) ->
                System.out.println("  " + date + " : " + ConsoleUI.colorStatus(present ? "PRESENT" : "ABSENT", 7))
            );
        }
        System.out.println(ConsoleUI.CYAN + "====================================================" + ConsoleUI.RESET);
    }

    private static void viewStudentAssignmentsOnly(String rollNo) {
        Student s = DatabaseManager.loadSingleStudent(rollNo);
        if (s == null) return;

        System.out.println("\n" + ConsoleUI.CYAN + "====================================================" + ConsoleUI.RESET);
        System.out.println(ConsoleUI.BOLD + "Assignments for " + s.name + " (" + s.rollNo + ")" + ConsoleUI.RESET);
        System.out.printf("Submitted: %d/%d  |  Average Score: %.1f / 100%n",
                s.getSubmittedCount(), s.assignments.size(), s.getAverageAssignmentScore());
        System.out.println("----------------------------------------------------");
        if (s.assignments.isEmpty()) {
            System.out.println("  No assignments recorded yet.");
        } else {
            for (Assignment a : s.assignments) {
                System.out.printf("  - %-22s | %s | Score: %.1f%n",
                        a.title, ConsoleUI.colorStatus(a.status, 9), a.score);
            }
        }
        System.out.println(ConsoleUI.CYAN + "====================================================" + ConsoleUI.RESET);
    }

    private static void generatePdfReport() {
        Map<String, Student> students = DatabaseManager.loadAllStudents();
        String desktopPath = System.getProperty("user.home") + File.separator + "Desktop";
        File desktopDir = new File(desktopPath);
        String filename = (desktopDir.exists() && desktopDir.isDirectory())
                ? desktopPath + File.separator + "Attendance_Assignment_Report.pdf"
                : "Attendance_Assignment_Report.pdf";

        SimplePdfWriter pdf = new SimplePdfWriter();
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));

        pdf.addTitle("AUTOMATED ATTENDANCE & ASSIGNMENT REPORT");
        pdf.addSubtitle("Generated On: " + timestamp + "  |  Total Students: " + students.size());
        pdf.addLineSeparator();

        String header = String.format("%-8s %-16s %-7s %-8s %-10s %-8s %-8s",
                "ROLL NO", "NAME", "CLASS", "ATTEND%", "STATUS", "ASSIGN.", "AVG");
        pdf.addMonospaceRow(header, true);
        pdf.addMonospaceRow("----------------------------------------------------------------------", false);

        List<Student> defaultersList = new ArrayList<>();
        double totalAttendance = 0.0, totalAvgScore = 0.0;
        int activeAttCount = 0;

        for (Student s : students.values()) {
            double att = s.getAttendancePercentage();
            double avg = s.getAverageAssignmentScore();
            totalAvgScore += avg;

            if (s.getTotalClasses() > 0) {
                totalAttendance += att;
                activeAttCount++;
                if (att < 75.0) defaultersList.add(s);
            }

            String row = String.format("%-8s %-16s %2d/%-4d %6.1f%%  %-10s %d/%-6d %6.1f",
                    s.rollNo, truncate(s.name, 16), s.getAttendedClasses(), s.getTotalClasses(),
                    att, s.getAttendanceStatus(), s.getSubmittedCount(), s.assignments.size(), avg);
            pdf.addMonospaceRow(row, false);
        }

        pdf.addMonospaceRow("----------------------------------------------------------------------", false);
        double classAvgAtt = activeAttCount == 0 ? 0.0 : totalAttendance / activeAttCount;
        double classAvgScore = students.isEmpty() ? 0.0 : totalAvgScore / students.size();

        pdf.addSectionHeader("CLASS SUMMARY");
        pdf.addSubtitle(String.format("Class Average Attendance : %.1f%%", classAvgAtt));
        pdf.addSubtitle(String.format("Class Average Score      : %.1f / 100", classAvgScore));
        pdf.addSubtitle("Attendance Defaulters    : " + defaultersList.size() + " student(s) below 75%");

        if (!defaultersList.isEmpty()) {
            pdf.addSectionHeader("DEFAULTERS LIST (ATTENDANCE < 75%)");
            for (Student d : defaultersList) {
                pdf.addMonospaceRow(String.format("- %s (%s): %.1f%% | %s",
                        d.name, d.rollNo, d.getAttendancePercentage(), d.getAttendanceAdvice()), false);
            }
        }

        try {
            pdf.saveToFile(filename);
            File savedFile = new File(filename);
            System.out.println(ConsoleUI.GREEN + "PDF Report saved at: " + savedFile.getAbsolutePath() + ConsoleUI.RESET);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(savedFile);
        } catch (IOException e) {
            System.out.println(ConsoleUI.RED + "Error generating PDF: " + e.getMessage() + ConsoleUI.RESET);
        }
    }

    private static String truncate(String str, int maxLen) {
        return str.length() <= maxLen ? str : str.substring(0, maxLen - 2) + "..";
    }
}