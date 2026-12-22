/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.DTOs;

import com.example.demo.Entities.Group;
import com.example.demo.Entities.GroupMember;
import com.example.demo.Entities.User;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 *
 * @author 2005m
 */
@Component
public class GroupMapper implements IMapper<GroupResponse, Group> {

    private final UserMapper userMapper;
    private final PageMapper pageMapper;

    public GroupMapper(PageMapper pageMapper, UserMapper userMapper) {
        this.pageMapper = pageMapper;
        this.userMapper = userMapper;
    }

    @Override
    public GroupResponse toResponse(Group group) {
        User owner = group.getOwner();
        Long ownerId = (owner != null) ? owner.getId() : null;
        String ownerName = (owner != null) ? owner.getName() : null;

        List<GroupMemberResponse> memberResponses = (group.getMemberships() != null)
                ? group.getMemberships().stream()
                        .filter(Objects::nonNull)
                        .filter(m -> m.getUser() != null)
                        .map(this::toMemberResponse)
                        .collect(Collectors.toList())
                : Collections.emptyList();

        return new GroupResponse(
                group.getId(),
                group.getName(),
                ownerId,
                ownerName,
                memberResponses,
                pageMapper.toResponseList(group.getPages())
        );
    }

    public GroupMemberResponse toMemberResponse(GroupMember membership) {
        User u = membership.getUser();
        return new GroupMemberResponse(
                u.getId(),
                u.getName(),
                u.getSurName(),
                u.geteMail(),
                membership.getRole(),
                membership.getJoinedAt()
        );
    }

    public List<GroupResponse> toResponseList(List<Group> groupList) {
        if (groupList == null) {
            return Collections.emptyList();
        }
        return (List<GroupResponse>) groupList.stream().map(this::toResponse).collect(Collectors.toList());
    }

    public Group toEntity(GroupRequest gReq) {
        Group group = new Group();
        group.setName(gReq.getName());
        group.setPassword(gReq.getPassword());
        return group;
    }

}
