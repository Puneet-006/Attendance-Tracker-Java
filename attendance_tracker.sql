CREATE DATABASE IF NOT EXISTS attendance_tracker;
USE attendance_tracker;

-- 1. Users Table (Staff & Student Login)
CREATE TABLE IF NOT EXISTS users (
    username VARCHAR(50) PRIMARY KEY,
    password VARCHAR(100) NOT NULL,
    role ENUM('STAFF', 'STUDENT') NOT NULL,
    roll_no VARCHAR(20) NULL
);

-- 2. Students Table
CREATE TABLE IF NOT EXISTS students (
    roll_no VARCHAR(20) PRIMARY KEY,
    name VARCHAR(100) NOT NULL
);

-- 3. Attendance Table
CREATE TABLE IF NOT EXISTS attendance (
    roll_no VARCHAR(20) NOT NULL,
    date DATE NOT NULL,
    is_present BOOLEAN NOT NULL,
    PRIMARY KEY (roll_no, date),
    FOREIGN KEY (roll_no) REFERENCES students(roll_no) ON DELETE CASCADE
);

-- 4. Assignments Table
CREATE TABLE IF NOT EXISTS assignments (
    id INT AUTO_INCREMENT PRIMARY KEY,
    roll_no VARCHAR(20) NOT NULL,
    title VARCHAR(150) NOT NULL,
    status ENUM('SUBMITTED', 'LATE', 'PENDING') NOT NULL,
    score DOUBLE NOT NULL,
    FOREIGN KEY (roll_no) REFERENCES students(roll_no) ON DELETE CASCADE
);

-- Seed Default Staff & Sample Student Accounts
INSERT IGNORE INTO users (username, password, role, roll_no) VALUES
('admin', 'admin123', 'STAFF', NULL),
('CS101', '1234', 'STUDENT', 'CS101'),
('CS102', '1234', 'STUDENT', 'CS102'),
('CS103', '1234', 'STUDENT', 'CS103');

-- Seed Sample Students
INSERT IGNORE INTO students (roll_no, name) VALUES
('CS101', 'Aarav Sharma'),
('CS102', 'Priya Nair'),
('CS103', 'Rohan Verma');

-- Seed Sample Attendance Records
INSERT IGNORE INTO attendance (roll_no, date, is_present) VALUES
('CS101', '2026-12-10', TRUE),  ('CS101', '2026-12-11', TRUE),
('CS101', '2026-12-12', TRUE),  ('CS101', '2026-12-13', FALSE),
('CS102', '2026-12-10', TRUE),  ('CS102', '2026-12-11', FALSE),
('CS102', '2026-12-12', FALSE), ('CS102', '2026-12-13', TRUE),
('CS103', '2026-12-10', TRUE),  ('CS103', '2026-12-11', TRUE),
('CS103', '2026-12-12', TRUE),  ('CS103', '2026-12-13', TRUE);

-- Seed Sample Assignments
INSERT INTO assignments (roll_no, title, status, score) VALUES
('CS101', 'Java Compiler Lab', 'SUBMITTED', 92.0),
('CS101', 'Data Structures', 'SUBMITTED', 88.5),
('CS102', 'Java Compiler Lab', 'LATE', 74.0),
('CS102', 'Data Structures', 'PENDING', 0.0),
('CS103', 'Java Compiler Lab', 'SUBMITTED', 95.0),
('CS103', 'Data Structures', 'SUBMITTED', 91.0);