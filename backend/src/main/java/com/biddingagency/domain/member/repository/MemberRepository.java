package com.biddingagency.domain.member.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Member repository
 */
@Repository
public interface MemberRepository extends JpaRepository<Member, UUID> {

    /**
     * Find member by email
     */
    Optional<Member> findByEmail(String email);

    // 동시에 틀려도 횟수가 빠지지 않도록 행을 잡고 센다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.email = :email")
    Optional<Member> findByEmailForUpdate(@Param("email") String email);

    // 관리자 추가가 두 번 와도 한 번만 되도록 회원 행을 잡는다 (CR-207)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Check if email exists
     */
    boolean existsByEmail(String email);

    /** 승인 대기 고객은 서비스 알림을 받지 않는다 (CR-228, BIZ-175) */
    List<Member> findByRoleAndApprovalStatus(Member.Role role, MemberApprovalStatus approvalStatus);

    Page<Member> findByApprovalStatus(MemberApprovalStatus approvalStatus, Pageable pageable);

    /** 관리자 콘솔 로그인 이메일은 대소문자를 가리지 않는다. 관리자 추가 찾기가 쓴다 (CR-207) */
    Optional<Member> findByEmailIgnoreCase(String email);

    List<Member> findByRoleOrderByEmailAsc(Member.Role role);

    long countByRoleAndAdminGradeId(Member.Role role, UUID adminGradeId);

    @Query("select m.adminGradeId, count(m) from Member m where m.role = :role and m.adminGradeId is not null"
            + " group by m.adminGradeId")
    List<Object[]> countByRoleGroupByAdminGrade(@Param("role") Member.Role role);

    @Query("select m from Member m where m.role = :role and m.adminGradeId in"
            + " (select g.id from AdminGrade g where g.superAdmin = true or :menu member of g.menus)")
    List<Member> findByRoleAndOpenMenu(@Param("role") Member.Role role, @Param("menu") AdminMenu menu);

    /** 관리자 알림 메일 수신자. 그 메일이 가리키는 메뉴를 열 수 있는 관리자만이다 (CR-207, BIZ-158) */
    default List<Member> findAdminsWithMenu(AdminMenu menu) {
        return findByRoleAndOpenMenu(Member.Role.ADMIN, menu);
    }

}
