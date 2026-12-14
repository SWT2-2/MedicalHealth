package com.neusoft.cloudclinic.auth.repository;

import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByUsername(String username);

    Optional<UserAccount> findByAccountId(Long accountId);

    boolean existsByUsername(String username);

    boolean existsByAccountId(Long accountId);

    Optional<UserAccount> findByPatientId(Long patientId);

    boolean existsByPatientId(Long patientId);

    Optional<UserAccount> findByStaffId(Long staffId);

    boolean existsByStaffId(Long staffId);

    List<UserAccount> findByUsernameEndingWithAndAccountStatus(String suffix, AccountStatus accountStatus);

    @Query("select distinct u from UserAccount u join u.roles r where r = :roleCode")
    List<UserAccount> findByRoleCode(String roleCode);
}
