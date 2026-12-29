package com.empire.investments.repository;

import com.empire.investments.model.MediaFile;
import com.empire.investments.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MediaFileRepository extends JpaRepository<MediaFile, Long> {
    List<MediaFile> findAllByOrderByCreatedAtDesc();
    List<MediaFile> findByUploadedByOrderByCreatedAtDesc(User user);
    Optional<MediaFile> findByFilename(String filename);

    /** A login is deleted: the files it uploaded stay. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update MediaFile m set m.uploadedBy = null where m.uploadedBy = :u")
    int detach(@org.springframework.data.repository.query.Param("u") User u);
}
