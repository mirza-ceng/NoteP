/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Controllers;

/**
 *
 * @author 2005m
 */
import com.example.demo.Bussiness.GroupService;
import com.example.demo.DTOs.GroupPasswordUpdateRequest;
import com.example.demo.DTOs.GroupRequest;
import com.example.demo.DTOs.GroupResponse;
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

    public GroupController(GroupService groupService) {
        this.groupService = groupService;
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

}
