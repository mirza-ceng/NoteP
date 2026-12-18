/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Controllers;

/**
 *
 * @author 2005m
 */
import com.example.demo.Bussiness.GroupInviteService;
import com.example.demo.Bussiness.GroupService;
import com.example.demo.DTOs.GroupInviteRequest;
import com.example.demo.DTOs.GroupInviteResponse;
import com.example.demo.DTOs.GroupPasswordUpdateRequest;
import com.example.demo.DTOs.GroupRequest;
import com.example.demo.DTOs.GroupResponse;
import com.example.demo.DTOs.GroupRoleUpdateRequest;
import com.example.demo.DTOs.JoinByInviteRequest;
import com.example.demo.DTOs.JoinRequest;
import com.example.demo.DTOs.PageRequest;
import com.example.demo.DTOs.PageResponse;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/groups")
@CrossOrigin
public class GroupController {

    private final GroupService groupService;
    private final GroupInviteService groupInviteService;

    public GroupController(GroupService groupService, GroupInviteService groupInviteService) {
        this.groupService = groupService;
        this.groupInviteService = groupInviteService;
    }

    @PostMapping("/create")
    public ResponseEntity<Map<String, String>> create(@Valid @RequestBody GroupRequest groupRequest) {
        groupService.createGroup(groupRequest);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Grup Olusturma Basarılı!");
        return ResponseEntity.ok(response);

    }

    @GetMapping("/my-groups")
    public ResponseEntity<List<GroupResponse>> getMyGroups() {
        return ResponseEntity.ok(groupService.getMyGroups());

    }

    @GetMapping("/{id}")
    public ResponseEntity<GroupResponse> getGroupById(@PathVariable Long id) {

        return ResponseEntity.ok(groupService.getGroupById(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, String>> leaveFromGroup(@PathVariable Long id) {
        groupService.leaveFromGroup(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Ayrılma işlemi başarılı.");
        return ResponseEntity.ok(response);

    }

    @PutMapping("/{id}/password")
    public ResponseEntity<Map<String, String>> updateGroupPassword(
            @PathVariable Long id,
            @Valid @RequestBody GroupPasswordUpdateRequest req) {
        groupService.updateGroupPassword(id, req);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Grup şifresi başarıyla güncellendi.");
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{id}/members/{userId}/role")
    public ResponseEntity<Map<String, String>> updateMemberRole(
            @PathVariable Long id,
            @PathVariable Long userId,
            @Valid @RequestBody GroupRoleUpdateRequest req) {
        groupService.updateMemberRole(id, userId, req);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Üye rolü başarıyla güncellendi.");
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<Map<String, String>> kickMember(
            @PathVariable Long id,
            @PathVariable Long userId) {
        groupService.kickMember(id, userId);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Üye gruptan çıkarıldı.");
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{id}/transfer-ownership/{newOwnerUserId}")
    public ResponseEntity<Map<String, String>> transferOwnership(
            @PathVariable Long id,
            @PathVariable Long newOwnerUserId) {
        groupService.transferOwnership(id, newOwnerUserId);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Grup kuruculuğu başarıyla devredildi.");
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}/delete")
    public ResponseEntity<Map<String, String>> deleteGroup(@PathVariable Long id) {
        groupService.deleteGroup(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Grup başarıyla silindi.");
        return ResponseEntity.ok(response);
    }

    @PostMapping("/join")
    public ResponseEntity<Map<String, String>> join(@Valid @RequestBody JoinRequest joinReq) {
        groupService.joinGroup(joinReq);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Gruba Katılım Basarılı!");
        return ResponseEntity.ok(response);

    }

    @GetMapping("/{id}/pages")
    public ResponseEntity<List<PageResponse>> getPages(
            @PathVariable Long id
    ) {

        return ResponseEntity.ok(groupService.getPages(id));

    }

    //GROUP PAGE 
    @PutMapping("/{id}/pages/{pageId}")//groupid--pageid
    public ResponseEntity<Map<String, String>> updatePageOfGroup(@PathVariable Long id, @PathVariable Long pageId, @Valid @RequestBody PageRequest dto) {
        groupService.updatePageOfGroup(id, pageId, dto);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Update başarılı.");
        return ResponseEntity.ok(response);

    }

    @DeleteMapping("/{id}/pages/{pageId}")
    public ResponseEntity<Map<String, String>> removePageFromGroupByModerator(
            @PathVariable Long id,
            @PathVariable Long pageId) {
        groupService.removePageFromGroupByModerator(id, pageId);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Not gruptan çıkarıldı.");
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{id}/pages/{pageId}/copy")
    public ResponseEntity<PageResponse> copyPageFromGroup(
            @PathVariable Long id,
            @PathVariable Long pageId) {
        return ResponseEntity.ok(groupService.copyPageFromGroup(id, pageId));
    }

    // QR / DAVET SISTEMI
    @PostMapping("/{id}/invites")
    public ResponseEntity<GroupInviteResponse> createInvite(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) GroupInviteRequest req) {
        return ResponseEntity.ok(groupInviteService.createInvite(id, req));
    }

    @GetMapping("/{id}/invites")
    public ResponseEntity<List<GroupInviteResponse>> getActiveInvites(@PathVariable Long id) {
        return ResponseEntity.ok(groupInviteService.getActiveInvites(id));
    }

    @DeleteMapping("/{id}/invites/{inviteId}")
    public ResponseEntity<Map<String, String>> revokeInvite(
            @PathVariable Long id,
            @PathVariable Long inviteId) {
        groupInviteService.revokeInvite(id, inviteId);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Davet iptal edildi.");
        return ResponseEntity.ok(response);
    }

    @PostMapping("/join-by-invite")
    public ResponseEntity<GroupResponse> joinByInvite(@Valid @RequestBody JoinByInviteRequest req) {
        return ResponseEntity.ok(groupInviteService.joinByInvite(req));
    }

}
