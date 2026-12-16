# Automated Attendance & Assignment Tracker (Java + MySQL)

A console-based Student Attendance and Assignment Management System built in pure Java with JDBC persistence, ANSI terminal analytics, and a custom zero-dependency PDF 1.4 report generator.

## Features
- **Role-Based Authentication:** Separate portals for Staff (`admin` / `admin123`) and Students (Roll No / `1234`).
- **Attendance Logging & Stack Undo:** Daily attendance tracking with a `Stack`-based undo mechanism synced directly to MySQL.
- **75% Eligibility & Recovery Calculator:** Automatically flags defaulters (`< 75%`) and calculates the exact number of consecutive classes needed to reach 75% (or classes safe to skip).
- **Assignment Tracking:** Tracks `SUBMITTED`, `LATE`, and `PENDING` statuses along with automatic average score computation.
- **ANSI Color & ASCII Analytics:** Renders color-coded statuses and visual progress bars directly in the console.
- **Zero-Dependency PDF 1.4 Writer:** Compiles aligned, timestamped PDF reports using only built-in `java.io` libraries—no external PDF dependencies required.

## Tech Stack
- **Language:** Java (JDK 17+)
- **Database:** MySQL (via JDBC / `mysql-connector-j`)
- **Data Structures:** `LinkedHashMap`, `ArrayList`, `HashMap`, `Stack`

## Setup & How to Run
1. **Initialize the Database:**
   Run `attendance_tracker.sql` in MySQL Workbench or the MySQL CLI to create the `attendance_tracker` database, tables, and sample records.
2. **Configure Credentials:**
   Open `AttendanceAssignmentTracker.java` and update `DB_PASS` inside `DatabaseManager` with your local MySQL password.
3. **Compile & Run:**
   Ensure `mysql-connector-j` is in your classpath:
   ```bash
   # Windows
   javac -cp ".;mysql-connector-j-8.x.x.jar" AttendanceAssignmentTracker.java
   java -cp ".;mysql-connector-j-8.x.x.jar" AttendanceAssignmentTracker

   # Mac / Linux
   javac -cp ".:mysql-connector-j-8.x.x.jar" AttendanceAssignmentTracker.java
   java -cp ".:mysql-connector-j-8.x.x.jar" AttendanceAssignmentTracker
