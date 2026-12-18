package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.auth.JwtService;
import com.paylink.paylink_backend.auth.SecurityConfig;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(KycController.class)
@Import(SecurityConfig.class)
class KycControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private KycService kycService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private JwtService jwtService;

    @Test
    @WithMockUser(username = "customer@paylink.com", roles = "CUSTOMER")
    void verifyUser_customerRole_returns403Forbidden() throws Exception {

        mockMvc.perform(patch("/api/admin/users/1/kyc"))
                .andExpect(status().isForbidden());

        verify(kycService, never()).verifyUser(1, 1);
    }

    @Test
    @WithMockUser(username = "support@paylink.com", roles = "SUPPORT")
    void verifyUser_supportRole_returns200Ok() throws Exception {
        User support = new User();
        support.setUserId(5);
        support.setEmail("support@paylink.com");
        when(userRepository.findByEmail("support@paylink.com")).thenReturn(Optional.of(support));

        mockMvc.perform(patch("/api/admin/users/1/kyc"))
                .andExpect(status().isOk());

        verify(kycService).verifyUser(1, 5);
    }
}
