package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);
    List<User> findByRole(Role role);
    List<User> findAllByOrderByIdAsc();
    long countByStatus(AccountStatus status);
}
