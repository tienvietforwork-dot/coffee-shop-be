package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CriteriaRuleDTO;
import com.coffeeshop.crm.dto.request.CustomerGroupRequest;
import com.coffeeshop.crm.entity.CustomerGroup;
import com.coffeeshop.crm.entity.CustomerGroupMember;
import com.coffeeshop.crm.entity.Customer;
import com.coffeeshop.crm.repository.CustomerAnalyticsRepository;
import com.coffeeshop.crm.repository.CustomerGroupMemberRepository;
import com.coffeeshop.crm.repository.CustomerGroupRepository;
import com.coffeeshop.crm.repository.CustomerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerGroupServiceTest {
    @Mock CustomerGroupRepository groupRepository;
    @Mock CustomerGroupMemberRepository memberRepository;
    @Mock CustomerRepository customerRepository;
    @Mock CustomerAnalyticsRepository analyticsRepository;
    @Mock ObjectMapper objectMapper;
    @InjectMocks CustomerGroupService groupService;

    @Test
    void automaticGroupRequiresAtLeastOneRule() {
        CustomerGroupRequest request = request("AUTOMATIC", null);

        assertThrows(IllegalArgumentException.class, () -> groupService.createGroup(request));
        verify(groupRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void manualGroupRejectsAutomaticRules() {
        CustomerGroupRequest request = request("MANUAL", CriteriaRuleDTO.builder().minOrders(2).build());

        assertThrows(IllegalArgumentException.class, () -> groupService.createGroup(request));
        verify(groupRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void automaticGroupRejectsInvalidSpendRange() {
        CustomerGroupRequest request = request("AUTOMATIC", CriteriaRuleDTO.builder()
                .minSpend(BigDecimal.valueOf(100)).maxSpend(BigDecimal.valueOf(50)).build());

        assertThrows(IllegalArgumentException.class, () -> groupService.createGroup(request));
        verify(groupRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void evaluationReplacesAutomaticMembersWithCurrentMatches() {
        ObjectMapper mapper = new ObjectMapper();
        CustomerGroup potential = automaticGroup(mapper, 1L, "Tiềm năng", 1);
        Customer existing = customer(99L);
        Customer fresh = customer(100L);
        when(groupRepository.findById(1L)).thenReturn(Optional.of(potential));
        when(analyticsRepository.matchingCustomerIds(any(), any(), eq(1), any(), any(), any(), any())).thenReturn(List.of(99L, 100L));
        when(customerRepository.findAllById(List.of(99L, 100L))).thenReturn(List.of(existing, fresh));
        // #99 is still a (manual) member after automatic members are cleared, so it is not re-added.
        when(memberRepository.existsByGroupIdAndCustomerIdAndDelFlagFalse(1L, 99L)).thenReturn(true);
        when(memberRepository.existsByGroupIdAndCustomerIdAndDelFlagFalse(1L, 100L)).thenReturn(false);

        int result = serviceWith(mapper).evaluateAutomaticGroup(1L);

        assertEquals(2, result);
        verify(memberRepository).softDeleteAutomaticMembers(1L);
        ArgumentCaptor<CustomerGroupMember> saved = ArgumentCaptor.forClass(CustomerGroupMember.class);
        verify(memberRepository).save(saved.capture());
        assertEquals(1L, saved.getValue().getGroupId());
        assertEquals(100L, saved.getValue().getCustomerId());
        assertEquals(false, saved.getValue().getIsManual());
        verify(groupRepository).save(potential);
    }

    @Test
    void evaluationRejectsManualGroups() {
        CustomerGroup manualGroup = new CustomerGroup();
        manualGroup.setId(3L);
        manualGroup.setGroupType("MANUAL");
        when(groupRepository.findById(3L)).thenReturn(Optional.of(manualGroup));

        assertThrows(IllegalArgumentException.class, () -> serviceWith(new ObjectMapper()).evaluateAutomaticGroup(3L));
        verify(memberRepository, never()).softDeleteAutomaticMembers(any());
    }

    @Test
    void removingCustomerFromAutomaticGroupRecordsManualExclusion() {
        ObjectMapper mapper = new ObjectMapper();
        CustomerGroup vip = automaticGroup(mapper, 2L, "VIP", 3);
        when(groupRepository.findById(2L)).thenReturn(Optional.of(vip));
        when(customerRepository.findById(99L)).thenReturn(Optional.of(customer(99L)));
        when(memberRepository.findByGroupIdAndCustomerIdAndDelFlagFalse(2L, 99L)).thenReturn(Optional.empty());

        serviceWith(mapper).removeMember(2L, 99L);

        ArgumentCaptor<CustomerGroupMember> saved = ArgumentCaptor.forClass(CustomerGroupMember.class);
        verify(memberRepository).save(saved.capture());
        assertEquals(2L, saved.getValue().getGroupId());
        assertEquals(99L, saved.getValue().getCustomerId());
        assertEquals(true, saved.getValue().getIsManual());
        assertEquals(true, saved.getValue().getIsExcluded());
    }

    private CustomerGroupService serviceWith(ObjectMapper mapper) {
        return new CustomerGroupService(groupRepository, memberRepository, customerRepository, analyticsRepository, mapper);
    }

    @Test
    void addingCustomerCreatesManualMembership() {
        CustomerGroup target = new CustomerGroup();
        target.setId(2L);
        when(groupRepository.findById(2L)).thenReturn(Optional.of(target));
        when(customerRepository.findById(99L)).thenReturn(Optional.of(customer(99L)));
        when(memberRepository.findByGroupIdAndCustomerIdAndDelFlagFalse(2L, 99L)).thenReturn(Optional.empty());
        when(memberRepository.save(any(CustomerGroupMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CustomerGroupMember added = serviceWith(new ObjectMapper()).addMember(2L, 99L);

        assertEquals(2L, added.getGroupId());
        assertEquals(99L, added.getCustomerId());
        assertEquals(true, added.getIsManual());
        assertEquals(false, added.getIsExcluded());
    }

    @Test
    void addingPreviouslyExcludedCustomerReincludesThem() {
        CustomerGroup target = new CustomerGroup();
        target.setId(2L);
        CustomerGroupMember excluded = new CustomerGroupMember();
        excluded.setGroupId(2L);
        excluded.setCustomerId(99L);
        excluded.setIsManual(true);
        excluded.setIsExcluded(true);
        when(groupRepository.findById(2L)).thenReturn(Optional.of(target));
        when(customerRepository.findById(99L)).thenReturn(Optional.of(customer(99L)));
        when(memberRepository.findByGroupIdAndCustomerIdAndDelFlagFalse(2L, 99L)).thenReturn(Optional.of(excluded));

        CustomerGroupMember result = serviceWith(new ObjectMapper()).addMember(2L, 99L);

        assertEquals(false, result.getIsExcluded());
        assertEquals(true, result.getIsManual());
    }

    private Customer customer(long id) {
        Customer customer = new Customer();
        customer.setId(id);
        return customer;
    }

    private CustomerGroup automaticGroup(ObjectMapper mapper, long id, String name, int minOrders) {
        CustomerGroup group = new CustomerGroup();
        group.setId(id);
        group.setName(name);
        group.setGroupType("AUTOMATIC");
        group.setCriteriaRule(mapper.createObjectNode().put("minOrders", minOrders));
        return group;
    }

    private CustomerGroupRequest request(String groupType, CriteriaRuleDTO rule) {
        CustomerGroupRequest request = new CustomerGroupRequest();
        request.setName("Nhóm kiểm thử");
        request.setGroupType(groupType);
        request.setCriteriaRule(rule);
        return request;
    }
}
