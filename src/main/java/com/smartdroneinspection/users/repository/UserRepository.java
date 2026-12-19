package com.smartdroneinspection.users.repository;

import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

  Optional<User> findByNormalizedEmail(String normalizedEmail);

  Optional<User> findDetailedById(UUID id);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where u.id = :id")
  Optional<User> findForAssignmentUpdate(@Param("id") UUID id);

  /**
   * Every account the platform administrator manages, with its roles.
   *
   * <p>Platform-wide on purpose: an ADMIN manages enterprise workspaces and the
   * administrator-managed accounts inside them, so this is not scoped to one tenant.
   */
  @Query("select distinct u from User u order by u.email")
  List<User> findAllWithRoles();

  @Query(
      "select u from User u where u.role = com.smartdroneinspection.users.domain.enums.UserRole.INSPECTOR "
          + "and u.status = com.smartdroneinspection.users.domain.enums.UserStatus.ACTIVE "
          + "and not exists (select p from InspectorAssignmentPause p where p.inspectorId = u.id) "
          + "order by u.fullName asc")
  List<User> findActiveInspectorPartners();

  @Query(
      "select u from User u where u.role = com.smartdroneinspection.users.domain.enums.UserRole.MANAGER "
          + "and u.status = com.smartdroneinspection.users.domain.enums.UserStatus.ACTIVE "
          + "order by u.fullName asc")
  List<User> findActiveManagers();

  @Query(
      "select u from User u where u.role = com.smartdroneinspection.users.domain.enums.UserRole.ADMIN "
          + "and u.status = com.smartdroneinspection.users.domain.enums.UserStatus.ACTIVE "
          + "order by u.fullName asc")
  List<User> findActiveAdmins();

  boolean existsByRole(UserRole role);

  @Query("select count(u) > 0 from User u where cast(u.role as string) = :roleName")
  boolean existsByRoleName(@Param("roleName") String roleName);

  @Query(
      "select distinct u from User u where u.role = com.smartdroneinspection.users.domain.enums.UserRole.INSPECTOR order by u.fullName")
  List<User> findAllInspectors();
}
