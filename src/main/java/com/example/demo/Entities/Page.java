/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Entities;

import com.fasterxml.jackson.annotation.*;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 *
 * @author 2005m
 */
@Entity
@Table(name = "page")
@EntityListeners(AuditingEntityListener.class)
public class Page {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "page_id")
    private Long id;

    @Column(name = "title", nullable = false)
    private String title;
    @Column(name = "content", columnDefinition = "TEXT")
    private String content;
    @CreatedDate
    @Column(updatable = false)
    private LocalDateTime createdDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToMany
    @JoinTable(
            name = "group_pages",
            joinColumns = @JoinColumn(name = "page_id"),
            inverseJoinColumns = @JoinColumn(name = "group_id")
    )
    private List<Group> groups = new ArrayList<>();

    @LastModifiedDate
    private LocalDateTime lastUpdateDate;

    @OneToMany(mappedBy = "page", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Attachment> attachments = new ArrayList<>();

    public void addGroup(Group group) {
        if (group == null) {
            return;
        }
        boolean exists = groups.stream()
                .anyMatch(g -> g == group || (g.getId() != null && g.getId().equals(group.getId())));
        if (!exists) {
            groups.add(group);
        }
        if (org.hibernate.Hibernate.isInitialized(group.getPages()) && group.getPages() != null) {
            boolean pageExists = group.getPages().stream()
                    .anyMatch(p -> p == this || (p.getId() != null && p.getId().equals(this.id)));
            if (!pageExists) {
                group.getPages().add(this);
            }
        }
    }

    public void removeGroup(Group group) {
        if (group == null) {
            return;
        }
        groups.removeIf(g -> g == group || (g.getId() != null && g.getId().equals(group.getId())));
        if (org.hibernate.Hibernate.isInitialized(group.getPages()) && group.getPages() != null) {
            group.getPages().removeIf(p -> p == this || (p.getId() != null && p.getId().equals(this.id)));
        }
    }

    public void clearGroups() {
        for (Group group : new ArrayList<>(groups)) {
            removeGroup(group);
        }
    }

    public void addAttachment(Attachment attachment) {
        getAttachments().add(attachment);
        attachment.setPage(this);
        
    }

    public void removeAttachment(Attachment attachment) {
        getAttachments().remove(attachment);
        attachment.setPage(null);
    }

    

    public Page(String title, String content) {
        this.title = title;
        this.content = content;
        this.createdDate = LocalDateTime.now();
        
    }

    public Page() {
    }

    public List<Attachment> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<Attachment> attachments) {
        this.attachments = attachments;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public LocalDateTime getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(LocalDateTime createdDate) {
        this.createdDate = createdDate;
    }

    public LocalDateTime getLastUpdateDate() {
        return lastUpdateDate;
    }

    public void setLastUpdateDate(LocalDateTime lastUpdateDate) {
        this.lastUpdateDate = lastUpdateDate;
    }

    /**
     * @return the user
     */
    public User getUser() {
        return user;
    }

    /**
     * @param user the user to set
     */
    public void setUser(User user) {
        this.user = user;
    }

    public List<Group> getGroups() {
        return groups;
    }

    public void setGroups(List<Group> groups) {
        this.groups = groups != null ? groups : new ArrayList<>();
    }
}
