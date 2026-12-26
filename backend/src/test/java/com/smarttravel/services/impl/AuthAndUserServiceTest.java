package com.smarttravel.services.impl;

import com.smarttravel.dto.request.ChangePasswordRequest;
import com.smarttravel.dto.request.ForgotPasswordRequest;
import com.smarttravel.dto.request.LoginRequest;
import com.smarttravel.dto.request.RegisterRequest;
import com.smarttravel.dto.request.ResendOtpRequest;
import com.smarttravel.dto.request.ResetPasswordRequest;
import com.smarttravel.dto.request.UpdateProfileRequest;
import com.smarttravel.dto.request.VerifyOtpRequest;
import com.smarttravel.dto.response.JwtAuthResponse;
import com.smarttravel.dto.response.UserResponse;
import com.smarttravel.entities.Role;
import com.smarttravel.entities.User;
import com.smarttravel.enums.OtpType;
import com.smarttravel.enums.RoleEnum;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.RoleRepository;
import com.smarttravel.repositories.UserRepository;
import com.smarttravel.security.JwtProvider;
import com.smarttravel.services.OtpService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthAndUserServiceTest {

    @Mock private AuthenticationManager authenticationManager;
    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtProvider jwtProvider;
    @Mock private OtpService otpService;

    private AuthServiceImpl authService;
    private UserServiceImpl userService;

    private Role userRole;
    private Role vendorRole;
    private User activeUser;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                authenticationManager, userRepository, roleRepository, passwordEncoder, jwtProvider, otpService);
        userService = new UserServiceImpl(userRepository, passwordEncoder);

        userRole = new Role(1L, RoleEnum.ROLE_USER);
        vendorRole = new Role(2L, RoleEnum.ROLE_VENDOR);

        activeUser = User.builder()
                .email("user01@smarttravel.test")
                .password("$2a$10$encodedPassword")
                .fullName("Nguyen Test User")
                .phone("0901234567")
                .enabled(true)
                .emailVerified(true)
                .roles(new HashSet<>(Set.of(userRole)))
                .build();
        activeUser.setId(10L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void loginSucceedsForVerifiedActiveUser() {
        Authentication mockAuth = mock(Authentication.class);
        when(userRepository.findByEmail("user01@smarttravel.test")).thenReturn(Optional.of(activeUser));
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class))).thenReturn(mockAuth);
        when(jwtProvider.generateJwtToken(mockAuth)).thenReturn("jwt-access-token");

        JwtAuthResponse response = authService.login(new LoginRequest("user01@smarttravel.test", "Pass@1234"));

        assertEquals("jwt-access-token", response.getAccessToken());
        assertEquals("Bearer", response.getTokenType());
        assertEquals("user01@smarttravel.test", response.getUser().getEmail());
        assertTrue(response.getUser().getRoles().contains("ROLE_USER"));
    }

    @Test
    void loginRejectsUnverifiedBlacklistedNotFoundAndBadCredentials() {
        when(userRepository.findByEmail("missing@smarttravel.test")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> authService.login(new LoginRequest("missing@smarttravel.test", "Pass@1234")));

        activeUser.setEmailVerified(false);
        when(userRepository.findByEmail("user01@smarttravel.test")).thenReturn(Optional.of(activeUser));
        BadRequestException unverifiedEx = assertThrows(BadRequestException.class,
                () -> authService.login(new LoginRequest("user01@smarttravel.test", "Pass@1234")));
        assertTrue(unverifiedEx.getMessage().contains("OTP"));

        activeUser.setEmailVerified(true);
        activeUser.setEnabled(false);
        BadRequestException lockedEx = assertThrows(BadRequestException.class,
                () -> authService.login(new LoginRequest("user01@smarttravel.test", "Pass@1234")));
        assertTrue(lockedEx.getMessage().contains("Blacklist"));

        activeUser.setEnabled(true);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));
        assertThrows(BadCredentialsException.class,
                () -> authService.login(new LoginRequest("user01@smarttravel.test", "WrongPass")));
    }

    @Test
    void registerCreatesNewUserAndHandlesExistingVerifiedOrUnverifiedEmail() {
        RegisterRequest req = new RegisterRequest("newuser@smarttravel.test", "Pass@1234", "New Tester", "0909888777", null);

        when(userRepository.findByEmail("newuser@smarttravel.test")).thenReturn(Optional.empty());
        when(roleRepository.findByName(RoleEnum.ROLE_USER)).thenReturn(Optional.of(userRole));
        when(passwordEncoder.encode("Pass@1234")).thenReturn("encoded-pass");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                u.setId(21L);
            }
            return u;
        });

        UserResponse created = authService.register(req);
        assertEquals(21L, created.getId());
        assertFalse(created.getEmailVerified());
        assertTrue(created.getEnabled());
        verify(otpService).generateAndSendOtp("newuser@smarttravel.test", OtpType.REGISTER);

        // Existing verified email rejected
        when(userRepository.findByEmail("user01@smarttravel.test")).thenReturn(Optional.of(activeUser));
        RegisterRequest duplicateReq = new RegisterRequest("user01@smarttravel.test", "Pass@1234", "Dup", "0901112222", null);
        assertThrows(BadRequestException.class, () -> authService.register(duplicateReq));

        // Existing unverified email refreshes info and resends OTP
        User unverified = User.builder()
                .email("pending@smarttravel.test")
                .fullName("Old Name")
                .enabled(true)
                .emailVerified(false)
                .roles(new HashSet<>(Set.of(userRole)))
                .build();
        unverified.setId(22L);
        when(userRepository.findByEmail("pending@smarttravel.test")).thenReturn(Optional.of(unverified));
        RegisterRequest retryReq = new RegisterRequest("pending@smarttravel.test", "NewPass@123", "Updated Name", "0905556666", Set.of("ROLE_VENDOR"));
        when(passwordEncoder.encode("NewPass@123")).thenReturn("encoded-new");

        UserResponse retried = authService.register(retryReq);
        assertEquals("Updated Name", retried.getFullName());
        assertFalse(retried.getEmailVerified());
        verify(otpService).generateAndSendOtp("pending@smarttravel.test", OtpType.REGISTER);

        // P0-01: Register ignores client-supplied privileged roles and always assigns ROLE_USER
        RegisterRequest roleReq = new RegisterRequest("vendornew@smarttravel.test", "Pass@1234", "Vendor New", "0903334444", Set.of("ROLE_ADMIN", "role_vendor"));
        when(userRepository.findByEmail("vendornew@smarttravel.test")).thenReturn(Optional.empty());
        when(roleRepository.findByName(RoleEnum.ROLE_USER)).thenReturn(Optional.of(userRole));

        UserResponse enforcedUser = authService.register(roleReq);
        assertTrue(enforcedUser.getRoles().contains("ROLE_USER"));
        assertFalse(enforcedUser.getRoles().contains("ROLE_ADMIN"));
        assertFalse(enforcedUser.getRoles().contains("ROLE_VENDOR"));
    }

    @Test
    void verifyOtpResendForgotAndResetPasswordLifecycle() {
        User unverified = User.builder()
                .email("otp@smarttravel.test")
                .fullName("OTP User")
                .enabled(true)
                .emailVerified(false)
                .roles(new HashSet<>(Set.of(userRole)))
                .build();
        unverified.setId(30L);

        VerifyOtpRequest verifyReq = new VerifyOtpRequest();
        verifyReq.setEmail("otp@smarttravel.test");
        verifyReq.setCode("654321");
        verifyReq.setType(OtpType.REGISTER);

        when(userRepository.findByEmail("otp@smarttravel.test")).thenReturn(Optional.of(unverified));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse verified = authService.verifyRegisterOtp(verifyReq);
        assertTrue(verified.getEmailVerified());
        verify(otpService).verifyOtp("otp@smarttravel.test", "654321", OtpType.REGISTER);

        // Resend REGISTER on already verified user -> rejected
        ResendOtpRequest resendReg = new ResendOtpRequest();
        resendReg.setEmail("otp@smarttravel.test");
        resendReg.setType(OtpType.REGISTER);
        assertThrows(BadRequestException.class, () -> authService.resendOtp(resendReg));

        // Resend REGISTER on unverified user -> succeeds
        unverified.setEmailVerified(false);
        authService.resendOtp(resendReg);
        verify(otpService).generateAndSendOtp("otp@smarttravel.test", OtpType.REGISTER);

        // Resend FORGOT_PASSWORD on existing vs missing user
        ResendOtpRequest resendForgot = new ResendOtpRequest();
        resendForgot.setEmail("user01@smarttravel.test");
        resendForgot.setType(OtpType.FORGOT_PASSWORD);
        when(userRepository.findByEmail("user01@smarttravel.test")).thenReturn(Optional.of(activeUser));
        authService.resendOtp(resendForgot);
        verify(otpService).generateAndSendOtp("user01@smarttravel.test", OtpType.FORGOT_PASSWORD);

        resendForgot.setEmail("unknown@smarttravel.test");
        when(userRepository.findByEmail("unknown@smarttravel.test")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> authService.resendOtp(resendForgot));

        // Forgot password checks: missing / unverified / blacklisted / valid
        ForgotPasswordRequest forgotReq = new ForgotPasswordRequest();
        forgotReq.setEmail("unknown@smarttravel.test");
        assertThrows(BadRequestException.class, () -> authService.forgotPassword(forgotReq));

        forgotReq.setEmail("otp@smarttravel.test");
        assertThrows(BadRequestException.class, () -> authService.forgotPassword(forgotReq));

        activeUser.setEnabled(false);
        forgotReq.setEmail("user01@smarttravel.test");
        assertThrows(BadRequestException.class, () -> authService.forgotPassword(forgotReq));

        activeUser.setEnabled(true);
        authService.forgotPassword(forgotReq);

        // Reset password updates encoded password
        ResetPasswordRequest resetReq = new ResetPasswordRequest();
        resetReq.setEmail("user01@smarttravel.test");
        resetReq.setCode("112233");
        resetReq.setNewPassword("StrongPass@2026");
        when(passwordEncoder.encode("StrongPass@2026")).thenReturn("encoded-strong");

        authService.resetPassword(resetReq);
        verify(otpService).verifyOtp("user01@smarttravel.test", "112233", OtpType.FORGOT_PASSWORD);
        assertEquals("encoded-strong", activeUser.getPassword());

        // Get current user
        UserResponse current = authService.getCurrentUser("user01@smarttravel.test");
        assertEquals("user01@smarttravel.test", current.getEmail());
        assertThrows(ResourceNotFoundException.class, () -> authService.getCurrentUser("unknown@smarttravel.test"));
    }

    @Test
    void userServiceProfileUpdateAvatarLimitAndChangePassword() {
        when(userRepository.findByEmail("user01@smarttravel.test")).thenReturn(Optional.of(activeUser));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse profile = userService.getCurrentUserProfile("user01@smarttravel.test");
        assertEquals("Nguyen Test User", profile.getFullName());

        UpdateProfileRequest updateReq = new UpdateProfileRequest("  Nguyen Updated  ", " 0988777666 ", " https://cdn.test/avatar.png ");
        UserResponse updated = userService.updateCurrentUserProfile("user01@smarttravel.test", updateReq);
        assertEquals("Nguyen Updated", updated.getFullName());
        assertEquals("0988777666", updated.getPhone());
        assertEquals("https://cdn.test/avatar.png", updated.getAvatarUrl());

        // Oversized avatar (> 2,000,000 chars) rejected
        String hugeAvatar = "a".repeat(2_000_005);
        UpdateProfileRequest oversizedReq = new UpdateProfileRequest("Name", "0901", hugeAvatar);
        assertThrows(BadRequestException.class,
                () -> userService.updateCurrentUserProfile("user01@smarttravel.test", oversizedReq));

        // Change password: wrong old password rejected
        when(passwordEncoder.matches("WrongOld", "$2a$10$encodedPassword")).thenReturn(false);
        assertThrows(BadRequestException.class,
                () -> userService.changePassword("user01@smarttravel.test", new ChangePasswordRequest("WrongOld", "NewPass@123")));
        verify(passwordEncoder, never()).encode("NewPass@123");

        // Change password: valid old password succeeds
        when(passwordEncoder.matches("OldPass@123", "$2a$10$encodedPassword")).thenReturn(true);
        when(passwordEncoder.encode("NewPass@123")).thenReturn("$2a$10$newEncoded");
        userService.changePassword("user01@smarttravel.test", new ChangePasswordRequest("OldPass@123", "NewPass@123"));
        assertEquals("$2a$10$newEncoded", activeUser.getPassword());

        // Get all users
        when(userRepository.findAll()).thenReturn(List.of(activeUser));
        List<UserResponse> users = userService.getAllUsers();
        assertEquals(1, users.size());
        assertNotNull(users.get(0).getEmail());
    }
}
