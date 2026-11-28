package com.fintrack.profile.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

interface ProfileRepository extends JpaRepository<Profile, UUID> {

    @Query("select p.userId from Profile p")
    List<UUID> findAllUserIds();
}
