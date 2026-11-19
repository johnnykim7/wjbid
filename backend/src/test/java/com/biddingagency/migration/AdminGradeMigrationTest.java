package com.biddingagency.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * 배포 때 V73 이 기존 관리자를 수퍼관리자 등급으로 옮기는지 본다.
 * 배포 뒤에는 수퍼관리자가 등급을 바꿀 수 있어 운영 DB 로는 배포 순간을 다시 볼 수 없으므로, 빈 DB 에 V72 까지 만들고 회원을 둔 뒤 V73 을 적용한다.
 */
@Testcontainers(disabledWithoutDocker = true)
class AdminGradeMigrationTest {

    // 상용 DB 와 같은 판이어야 마이그레이션 문법과 CHECK 제약이 상용과 같게 돈다
    @Container
    static final MariaDBContainer<?> DB = new MariaDBContainer<>("mariadb:10.11.10");

    @Test
    @DisplayName("IT-12-086 1 V73적용전관리자_적용뒤모두수퍼관리자등급")
    void adminsBeforeV73BecomeSuperAdmin() throws SQLException {
        migrateTo("72");
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO members (id, email, company_name, role) VALUES "
                    + "(UNHEX(REPLACE(UUID(), '-', '')), 'admin1@example.com', 'A', 'ADMIN'), "
                    + "(UNHEX(REPLACE(UUID(), '-', '')), 'admin2@example.com', 'B', 'ADMIN'), "
                    + "(UNHEX(REPLACE(UUID(), '-', '')), 'customer1@example.com', 'C', 'CUSTOMER')");
        }

        migrateTo("73");

        Map<String, Boolean> superByAdmin = new HashMap<>();
        try (Connection c = connect(); Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT m.email, g.super_admin FROM members m "
                        + "LEFT JOIN admin_grades g ON g.id = m.admin_grade_id WHERE m.role = 'ADMIN'")) {
            while (r.next()) {
                superByAdmin.put(r.getString(1), r.getObject(2) != null && r.getBoolean(2));
            }
        }
        assertThat(superByAdmin)
                .containsOnlyKeys("admin1@example.com", "admin2@example.com")
                .allSatisfy((email, isSuper) -> assertThat(isSuper).as(email).isTrue());
    }

    // 상용 앱처럼 MySQL 드라이버로 MariaDB 에 붙는다
    private static String url() {
        return "jdbc:mysql://" + DB.getHost() + ":" + DB.getMappedPort(3306) + "/" + DB.getDatabaseName()
                + "?useSSL=false&allowPublicKeyRetrieval=true";
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(url(), DB.getUsername(), DB.getPassword());
    }

    private static void migrateTo(String version) {
        Flyway.configure()
                .dataSource(url(), DB.getUsername(), DB.getPassword())
                .locations("classpath:db/migration")
                .target(version)
                .load()
                .migrate();
    }
}
