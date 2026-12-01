package com.biddingagency.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * 배포 때 V74 가 CR-174 회차의 리뷰 지적을 판정할 지적으로 옮기는지 본다 (CR-212, BIZ-145).
 * 배포 뒤에는 옮기기 전 모습이 남지 않으므로 빈 DB 에 V73 까지 만들고 예전 회차를 둔 뒤 V74 를 적용한다.
 */
@Testcontainers(disabledWithoutDocker = true)
class ReviewJudgeMigrationTest {

    // 상용 DB 와 같은 판이어야 마이그레이션 문법과 JSON 칸이 상용과 같게 돈다
    @Container
    static final MariaDBContainer<?> DB = new MariaDBContainer<>("mariadb:10.11.10");

    private static final String AT = "2026-11-20 10:00:00.000000";
    private static final String DECIDED_AT = "2026-11-21 09:30:00.000000";

    @Test
    @DisplayName("IT-10-175 6 TC-DOC-690 마이그레이션_V74옮기기")
    void v74MovesLegacyFindingsToIssues() throws SQLException {
        migrateTo("73");
        UUID review = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        UUID open = UUID.randomUUID();
        UUID applied = UUID.randomUUID();
        UUID declined = UUID.randomUUID();
        try (Connection c = connect()) {
            // 회차가 가리키는 입찰 건과 회원은 이 시험이 보는 것이 아니어서 외래 키 검사를 이 연결에서만 끈다
            try (Statement s = c.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
            }
            try (PreparedStatement p = c.prepareStatement("INSERT INTO proposal_reviews (id, bid_request_id, status, "
                    + "sections_json, started_by, started_at, finished_at, finding_count, created_at, updated_at) "
                    + "VALUES (?, ?, 'DONE', '[]', ?, ?, ?, 3, ?, ?)")) {
                p.setBytes(1, bytes(review));
                p.setBytes(2, bytes(UUID.randomUUID()));
                p.setBytes(3, bytes(admin));
                for (int i = 4; i <= 7; i++) {
                    p.setString(i, AT);
                }
                p.executeUpdate();
            }
            insertFinding(c, review, open, 1, "OPEN", null, null);
            insertFinding(c, review, applied, 2, "APPLIED", null, admin);
            insertFinding(c, review, declined, 3, "DECLINED", "근거 서류에 이미 있습니다", admin);
        }

        migrateTo("74");

        List<Object[]> issues = new ArrayList<>();
        List<Object[]> findings = new ArrayList<>();
        List<String> findingColumns = new ArrayList<>();
        String phase;
        try (Connection c = connect(); Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT id, kind, status, decline_reason, decided_by, decided_at, verdict "
                    + "FROM proposal_review_issues ORDER BY order_no")) {
                while (r.next()) {
                    issues.add(new Object[]{uuid(r.getBytes(1)), r.getString(2), r.getString(3), r.getString(4),
                            r.getBytes(5) == null ? null : uuid(r.getBytes(5)), r.getString(6), r.getString(7)});
                }
            }
            try (ResultSet r = s.executeQuery("SELECT id, issue_id, reviewer, selected FROM proposal_review_findings ORDER BY order_no")) {
                while (r.next()) {
                    findings.add(new Object[]{uuid(r.getBytes(1)), uuid(r.getBytes(2)), r.getString(3), r.getBoolean(4)});
                }
            }
            try (ResultSet r = s.executeQuery("SELECT column_name FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = 'proposal_review_findings'")) {
                while (r.next()) {
                    findingColumns.add(r.getString(1));
                }
            }
            try (ResultSet r = s.executeQuery("SELECT phase FROM proposal_reviews")) {
                r.next();
                phase = r.getString(1);
            }
        }

        String decidedAt = DECIDED_AT.substring(0, 19);
        assertThat(issues).extracting(i -> i[0], i -> i[1], i -> i[2], i -> i[3], i -> i[4],
                        i -> i[5] == null ? null : ((String) i[5]).substring(0, 19), i -> i[6])
                .containsExactly(
                        tuple(open, "LEGACY", "OPEN", null, null, null, null),
                        tuple(applied, "LEGACY", "APPLIED", null, admin, decidedAt, null),
                        tuple(declined, "LEGACY", "DECLINED", "근거 서류에 이미 있습니다", admin, decidedAt, null));
        assertThat(findings).extracting(f -> f[0], f -> f[1], f -> f[2], f -> f[3]).containsExactly(
                tuple(open, open, "CLAUDE", false),
                tuple(applied, applied, "CLAUDE", false),
                tuple(declined, declined, "CLAUDE", false));
        assertThat(findingColumns).doesNotContain("status", "decline_reason", "decided_by", "decided_at");
        assertThat(phase).isNull();
    }

    private static void insertFinding(Connection c, UUID review, UUID id, int orderNo, String status, String declineReason,
                                      UUID decidedBy) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO proposal_review_findings (id, review_id, order_no, "
                + "finding_type, critical, locations_json, problem, fix_direction, status, decline_reason, decided_by, "
                + "decided_at, created_at, updated_at) VALUES (?, ?, ?, 'PROOF', FALSE, '[]', '근거가 없습니다', "
                + "'붙임을 가리킵니다', ?, ?, ?, ?, ?, ?)")) {
            p.setBytes(1, bytes(id));
            p.setBytes(2, bytes(review));
            p.setInt(3, orderNo);
            p.setString(4, status);
            p.setString(5, declineReason);
            p.setBytes(6, decidedBy == null ? null : bytes(decidedBy));
            p.setString(7, decidedBy == null ? null : DECIDED_AT);
            p.setString(8, AT);
            p.setString(9, AT);
            p.executeUpdate();
        }
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static UUID uuid(byte[] raw) {
        ByteBuffer b = ByteBuffer.wrap(raw);
        return new UUID(b.getLong(), b.getLong());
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
