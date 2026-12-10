/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.GroupRequest;
import com.example.demo.DTOs.GroupResponse;
import com.example.demo.DTOs.JoinRequest;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.PageRequest;
import com.example.demo.DTOs.PageResponse;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.data.rest.webmvc.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 *
 * @author 2005m
 */
@Service
public class GroupService {

    private final BCryptPasswordEncoder passwordEncoder;
    private final PageRepository pageRepository;
    private final GroupRepository groupRepository;
    private final UserMapper userMapper;
    private final PageMapper pageMapper;
    private final GroupMapper groupMapper;
    private final SecurityContextUtil securityContextUtil;

    public GroupService(GroupRepository groupRepository,
            BCryptPasswordEncoder passwordEncoder,
            PageRepository pageRepository,
            UserMapper userMapper,
            PageMapper pageMapper,
            GroupMapper groupMapper,
            SecurityContextUtil securityContextUtil) {
        this.groupRepository = groupRepository;
        this.pageRepository = pageRepository;
        this.pageMapper = pageMapper;
        this.userMapper = userMapper;
        this.groupMapper = groupMapper;
        this.passwordEncoder = passwordEncoder;
        this.securityContextUtil = securityContextUtil;
    }

    @Transactional
    public void createGroup(GroupRequest groupRequest) {
        if (groupRepository.findByName(groupRequest.getName()).isPresent()) {
            throw new RuntimeException("Grup ismi kullanılmış!");

        }

        Group newGroup = groupMapper.toEntity(groupRequest);
        if (groupRequest.getPassword() != null) {
            newGroup.setPassword(passwordEncoder.encode(groupRequest.getPassword()));
        }

        if (newGroup.getMembers() == null) {
            newGroup.setMembers(new ArrayList<User>());
        }

        newGroup.getMembers().add(securityContextUtil.getAuthenticatedUser());
        groupRepository.save(newGroup);

    }

    @Transactional(readOnly = true)
    public List<GroupResponse> getMyGroups() {// use for just show groups!

        List<Group> groups = groupRepository.findByMembersId(securityContextUtil.getAuthenticatedUser().getId());

        return groupMapper.toResponseList(groups);

    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional(readOnly = true)
    public GroupResponse getGroupById(Long groupId) {
        Group group = groupRepository.findById(groupId).orElseThrow(() -> new RuntimeException("Grup Bulunamadı!"));
        GroupResponse groupResponse = new GroupResponse(group.getId(),
                group.getName(),
                userMapper.toResponseList(group.getMembers()),
                pageMapper.toResponseList(group.getPages())
        );
        return groupResponse;
    }

    @Transactional
    public void joinGroup(JoinRequest joinReq) {
        String groupName = joinReq.getGroupName();
        String password = joinReq.getPassword();
        Group group = groupRepository.findByName(groupName).orElseThrow(() -> new RuntimeException("Grup Bulunamadı!"));
        User u = securityContextUtil.getAuthenticatedUser();
        if (group.getMembers().contains(u)) {
            throw new RuntimeException("KULLANICI ZATEN GRUBA UYE!");
        }
        if (passwordEncoder.matches(password, group.getPassword())) {
            group.getMembers().add(u);
        } else {
            throw new RuntimeException("YANLIS SIFRE GIRDINIZ!");
        }

    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional
    public void leaveFromGroup(Long groupId) {
        User u = securityContextUtil.getAuthenticatedUser();
        Group group = groupRepository.findById(groupId).orElseThrow(() -> new RuntimeException("This group doesn't exist!"));
        group.getMembers().remove(u);
        u.getGroups().remove(group);
        groupRepository.save(group);

    }

    //PAGE 
    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional(readOnly = true)
    public List<PageResponse> getPages(Long groupId) {
        List<Page> pages = pageRepository.findByGroupId(groupId);
        return pages.stream().map(pageMapper::toResponse).collect(Collectors.toList());
    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name) and @appSecurity.isPageOwner(#pageId, authentication.name)")
    @Transactional
    public void updatePageOfGroup(Long groupId, Long pageId, PageRequest pageReq) {

        Page originPage = pageRepository.findByIdAndGroupId(pageId, groupId).orElseThrow(
                () -> new ResourceNotFoundException("Page not found!       "));

        pageMapper.updateEntityWithResponse(originPage, pageReq);

        pageRepository.save(originPage);
    }

}
