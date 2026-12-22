/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Entities;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 *
 * @author 2005m
 */
@Entity
@Table(name = "app_group")
public class Group {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "group_id")
    private Long id;
    @Column(name = "name", nullable = false)
    private String name;
    @Column(name = "password", nullable = false)
    private String password;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private User owner;

    @OneToMany(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<GroupMember> memberships = new ArrayList<>();

    @OneToMany(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<GroupInvite> invites = new ArrayList<>();
    
    @ManyToMany(mappedBy = "groups")
    private List<Page> pages = new ArrayList<>();

    @PreRemove
    private void detachPagesBeforeRemove() {
        if (pages != null) {
            for (Page page : new ArrayList<>(pages)) {
                page.removeGroup(this);
            }
        }
    }

    public GroupMember addMember(User user, GroupRole role) {
        if (user == null) {
            return null;
        }
        for (GroupMember existing : memberships) {
            User existingUser = existing.getUser();
            if (existingUser == user || (existingUser != null && existingUser.getId() != null && existingUser.getId().equals(user.getId()))) {
                return existing;
            }
        }
        GroupMember membership = new GroupMember(this, user, role);
        memberships.add(membership);
        return membership;
    }

    public Optional<GroupMember> findMemberByUserId(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return memberships.stream()
                .filter(m -> m.getUser() != null && userId.equals(m.getUser().getId()))
                .findFirst();
    }

    public boolean removeMemberByUserId(Long userId) {
        if (userId == null) {
            return false;
        }
        return memberships.removeIf(m -> m.getUser() != null && userId.equals(m.getUser().getId()));
    }

    public Group(String name, String password) {
        this.name = name;
        this.password = password;
    }

    public Group() {
    }

    public User getOwner() {
        return owner;
    }

    public void setOwner(User owner) {
        this.owner = owner;
    }

    public List<Page> getPages() {
        return pages;
    }

    public void setPages(List<Page> pages) {
        this.pages = pages;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public List<GroupMember> getMemberships() {
        return memberships;
    }

    public void setMemberships(List<GroupMember> memberships) {
        this.memberships = memberships;
    }

}
