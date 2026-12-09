package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.entity.Customer;
import com.coffeeshop.crm.entity.CustomerGroup;
import com.coffeeshop.crm.entity.CustomerGroupMember;
import com.coffeeshop.crm.repository.CustomerRepository;
import com.coffeeshop.crm.service.CustomerAuditService;
import com.coffeeshop.crm.service.CustomerGroupService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomerGroupControllerTest {

    @Test
    void exportUsesUtf8BomCsvAndEscapesQuotes() {
        CustomerGroupService service = mock(CustomerGroupService.class);
        CustomerRepository customers = mock(CustomerRepository.class);
        CustomerAuditService audit = mock(CustomerAuditService.class);

        CustomerGroup group = new CustomerGroup();
        group.setId(7L);
        group.setName("VIP, \"Vàng\"");
        CustomerGroupMember member = new CustomerGroupMember();
        member.setGroupId(7L);
        member.setCustomerId(4L);
        Customer customer = new Customer();
        customer.setId(4L);
        customer.setFullName("Nguyễn, \"A\"");
        customer.setPhone("0901234567");
        customer.setEmail("a@example.com");
        when(service.getGroup(7L)).thenReturn(group);
        when(service.getMembers(7L)).thenReturn(List.of(member));
        when(customers.findAllById(List.of(4L))).thenReturn(List.of(customer));

        var response = new CustomerGroupController(service, customers, audit).exportMembers(7L);
        String csv = new String(response.getBody(), StandardCharsets.UTF_8);

        assertTrue(csv.startsWith("﻿customer_id,full_name,phone,email,group_name,added_at\r\n"));
        assertTrue(csv.contains("4,\"Nguyễn, \"\"A\"\"\",\"0901234567\",\"a@example.com\",\"VIP, \"\"Vàng\"\"\","));
        assertTrue(response.getHeaders().getContentDisposition().getFilename().contains("customer-group-7.csv"));
        verify(audit).recordMany(eq(List.of(4L)), eq("CUSTOMER_EXPORT"), eq("CRM_GROUP_EXPORT"), any());
    }

    @Test
    void exportSkipsMembersWhoseCustomerNoLongerExists() {
        CustomerGroupService service = mock(CustomerGroupService.class);
        CustomerRepository customers = mock(CustomerRepository.class);
        CustomerGroup group = new CustomerGroup();
        group.setId(7L);
        group.setName("Nhóm");
        CustomerGroupMember member = new CustomerGroupMember();
        member.setCustomerId(99L);
        when(service.getGroup(7L)).thenReturn(group);
        when(service.getMembers(7L)).thenReturn(List.of(member));
        when(customers.findAllById(anyList())).thenReturn(List.of());

        var response = new CustomerGroupController(service, customers, mock(CustomerAuditService.class)).exportMembers(7L);
        String csv = new String(response.getBody(), StandardCharsets.UTF_8);

        assertTrue(csv.equals("﻿customer_id,full_name,phone,email,group_name,added_at\r\n"));
    }
}
