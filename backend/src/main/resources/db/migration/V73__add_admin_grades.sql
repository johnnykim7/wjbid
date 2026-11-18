-- CR-207 관리자 등급별 메뉴 권한 (BIZ-155~157)
-- 수퍼관리자 등급을 하나 만들고 지금 관리자를 모두 거기에 넣어, 배포 직후 쓰던 화면이 그대로 열린다
CREATE TABLE admin_grades (
    id BINARY(16) NOT NULL PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    super_admin BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uniq_admin_grades_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 수퍼관리자 등급은 행을 두지 않는다. 서버가 super_admin 이면 모든 메뉴로 본다
CREATE TABLE admin_grade_menus (
    grade_id BINARY(16) NOT NULL,
    menu VARCHAR(40) NOT NULL,
    PRIMARY KEY (grade_id, menu),
    CONSTRAINT fk_admin_grade_menus_grade FOREIGN KEY (grade_id) REFERENCES admin_grades(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO admin_grades (id, name, super_admin, created_at, updated_at)
VALUES (UNHEX(REPLACE(UUID(), '-', '')), '수퍼관리자', TRUE, NOW(6), NOW(6));

ALTER TABLE members
    ADD COLUMN admin_grade_id BINARY(16) NULL AFTER role,
    ADD INDEX idx_members_admin_grade (admin_grade_id),
    ADD CONSTRAINT fk_members_admin_grade FOREIGN KEY (admin_grade_id) REFERENCES admin_grades(id);

UPDATE members
SET admin_grade_id = (SELECT id FROM admin_grades WHERE super_admin = TRUE)
WHERE role = 'ADMIN';

ALTER TABLE members
    ADD CONSTRAINT chk_members_admin_grade CHECK (
        (role = 'ADMIN' AND admin_grade_id IS NOT NULL) OR (role <> 'ADMIN' AND admin_grade_id IS NULL));
