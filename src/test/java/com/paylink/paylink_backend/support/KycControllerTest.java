package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.auth.JwtAuthenticationFilter;
import com.paylink.paylink_backend.auth.SecurityConfig;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(KycController.class)
@AutoConfigureMockMvc
class KycControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private KycService kycService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Test
    @WithMockUser(username = "customer@paylink.com", roles = "CUSTOMER")
    void verifyUser_customerRole_returns403Forbidden() throws Exception {

        mockMvc.perform(patch("/api/admin/users/1/kyc"))
                .andExpect(status().isForbidden());

        verify(kycService, never()).verifyUser(1, 1);
    }
}