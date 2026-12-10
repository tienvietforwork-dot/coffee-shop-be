package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.service.Customer360Service;
import com.coffeeshop.crm.service.CustomerAddressService;
import com.coffeeshop.crm.service.CustomerAuditService;
import com.coffeeshop.crm.service.CustomerQualityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerControllerTest {
    @Mock Customer360Service customer360Service;
    @Mock CustomerAddressService addressService;
    @Mock CustomerQualityService qualityService;
    @Mock CustomerAuditService auditService;
    @InjectMocks CustomerController customerController;

    @Test
    void importCsvDelegatesToServiceAndReturnsItsSummary() {
        MockMultipartFile file = new MockMultipartFile("file", "khach-hang.csv", "text/csv",
                "fullName,phone\r\nNguyễn An,0901234567\r\n".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> summary = Map.of("imported", 1, "errors", java.util.List.of());
        when(customer360Service.importCustomers(file)).thenReturn(summary);

        var response = customerController.importCsv(file);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(summary, response.getBody());
    }

    @Test
    void searchRejectsOutOfRangePagingBeforeQuerying() {
        assertThrows(IllegalArgumentException.class, () -> customerController.search(null, -1, 20));
        assertThrows(IllegalArgumentException.class, () -> customerController.search(null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> customerController.search(null, 0, 101));

        verify(customer360Service, never()).searchCustomers(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}
