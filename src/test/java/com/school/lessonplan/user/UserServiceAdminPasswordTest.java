package com.school.lessonplan.user;

import com.school.lessonplan.audit.AuditService;
import com.school.lessonplan.auth.EmailVerificationCodeRepository;
import com.school.lessonplan.auth.PasswordResetTokenRepository;
import com.school.lessonplan.auth.RefreshTokenRepository;
import com.school.lessonplan.campus.CampusRepository;
import com.school.lessonplan.common.exception.FieldValidationException;
import com.school.lessonplan.department.DepartmentRepository;
import com.school.lessonplan.evaluation.EvaluationReplyRepository;
import com.school.lessonplan.lessonplan.LessonPlanRepository;
import com.school.lessonplan.mail.EmailOutboxRepository;
import com.school.lessonplan.mail.EmailService;
import com.school.lessonplan.notification.Notification;
import com.school.lessonplan.notification.NotificationRepository;
import com.school.lessonplan.role.RoleRepository;
import com.school.lessonplan.security.CurrentUser;
import com.school.lessonplan.share.LessonPlanShareRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceAdminPasswordTest {

    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private CampusRepository campusRepository;
    @Mock private LessonPlanRepository lessonPlanRepository;
    @Mock private EvaluationReplyRepository replyRepository;
    @Mock private LessonPlanShareRepository shareRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private EmailVerificationCodeRepository otpRepository;
    @Mock private PasswordResetTokenRepository resetTokenRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private EmailOutboxRepository emailOutboxRepository;
    @Mock private EmailService emailService;
    @Mock private AuditService auditService;
    @Mock private PasswordEncoder passwordEncoder;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(
            userRepository, roleRepository, departmentRepository, campusRepository,
            lessonPlanRepository, replyRepository, shareRepository, refreshTokenRepository,
            otpRepository, resetTokenRepository, notificationRepository, emailOutboxRepository,
            emailService, auditService, passwordEncoder
        );
    }

    @Test
    @DisplayName("BGH cập nhật mật khẩu giáo viên thành công, thu hồi token cũ, gửi thông báo và ghi Audit Log không lộ mật khẩu")
    void adminUpdatePasswordSuccess() {
        User teacher = new User();
        teacher.setId(20L);
        teacher.setLastName("Nguyễn");
        teacher.setGivenName("Văn An");
        teacher.setEmail("an.nguyen@school.edu.vn");
        teacher.setPasswordHash("old-hash");
        teacher.setTokenVersion(3);
        teacher.setFailedLoginCount(4);
        teacher.setLockedUntil(Instant.now().plusSeconds(600));

        User adminEntity = new User();
        adminEntity.setId(1L);
        adminEntity.setLastName("Ban");
        adminEntity.setGivenName("Giám Hiệu");
        adminEntity.setEmail("bgh@school.edu.vn");
        adminEntity.setPasswordHash("hashed");
        adminEntity.setStatus(UserStatus.ACTIVE);
        CurrentUser admin = new CurrentUser(
            adminEntity,
            Set.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
        );

        when(userRepository.findById(20L)).thenReturn(Optional.of(teacher));
        when(passwordEncoder.encode("NewPass123!")).thenReturn("encoded-new-hash");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User updated = userService.adminUpdatePassword(20L, "NewPass123!", admin);

        assertEquals("encoded-new-hash", updated.getPasswordHash());
        assertEquals(4, updated.getTokenVersion());
        assertEquals(0, updated.getFailedLoginCount());
        assertNull(updated.getLockedUntil());

        verify(refreshTokenRepository).deleteByUserId(20L);

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notifCaptor.capture());
        assertEquals("PASSWORD_UPDATED_BY_ADMIN", notifCaptor.getValue().getType());
        assertFalse(notifCaptor.getValue().getTitle().contains("NewPass123!"));

        ArgumentCaptor<String> auditMsgCaptor = ArgumentCaptor.forClass(String.class);
        verify(auditService).log(eq("ADMIN_UPDATE_PASSWORD"), eq("USER"), eq(20L), auditMsgCaptor.capture());
        assertTrue(auditMsgCaptor.getValue().contains("an.nguyen@school.edu.vn"));
        assertFalse(auditMsgCaptor.getValue().contains("NewPass123!"));
    }

    @Test
    @DisplayName("Từ chối mật khẩu yếu không đạt yêu cầu tối thiểu 8 ký tự gồm chữ và số")
    void adminUpdatePasswordRejectsWeakPassword() {
        assertThrows(FieldValidationException.class,
            () -> userService.adminUpdatePassword(20L, "1234567", null));
        assertThrows(FieldValidationException.class,
            () -> userService.adminUpdatePassword(20L, "onlyletters", null));
        assertThrows(FieldValidationException.class,
            () -> userService.adminUpdatePassword(20L, "123456789", null));

        verifyNoInteractions(userRepository, passwordEncoder, refreshTokenRepository);
    }
}
