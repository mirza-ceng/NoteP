/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Bussiness;

import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import org.springframework.stereotype.Component;

/**
 *
 * @author 2005m
 */
@Component("appSecurity")
public class AppSecurity {

    private final PageRepository pageRepository;
    private final GroupRepository groupRepository;

    public AppSecurity(PageRepository pageRepository, GroupRepository groupRepository) {
        this.pageRepository = pageRepository;
        this.groupRepository = groupRepository;
    }

    public boolean isPageOwner(Long pageId, String userEMail) {
        if (pageId == null || userEMail == null) {
            return false;
        }
        return pageRepository.existsByIdAndUserEMail(pageId, userEMail);
    }

    public boolean isGroupMember(Long groupId, String userEMail) {
        if (groupId == null || userEMail == null) {
            return false;
        }
        return groupRepository.existsByIdAndMembersEMail(groupId, userEMail);
    }

    public boolean isGroupOwner(Long groupId, String userEMail) {
        if (groupId == null || userEMail == null) {
            return false;
        }
        return groupRepository.existsByIdAndOwnerEMail(groupId, userEMail);
    }

}
