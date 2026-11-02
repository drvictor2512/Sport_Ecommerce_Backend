package backend.service;

import backend.dto.user.UpdateAccountAccessRequest;
import backend.exception.*;
import backend.model.*;
import backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.util.Optional;

class AccountAccessServiceTest {
    @Test void roleAndLockChangeUseConditionalUpdateWithoutSavingUserSnapshot() {
        UserRepository users = mock(UserRepository.class);
        AdminWrites writes = mock(AdminWrites.class);
        User before = User.builder().id("user").role(UserEnum.USER).status(UserStatus.ACTIVE).build();
        User after = User.builder().id("user").role(UserEnum.ADMIN).status(UserStatus.ACTIVE).locked(true).tokenVersion(1).build();
        when(users.findById("user")).thenReturn(Optional.of(before));
        when(writes.updateAccess(eq(before), eq(UserEnum.ADMIN), eq(true), eq("admin"))).thenReturn(after);
        var request = new UpdateAccountAccessRequest(); request.setRole(UserEnum.ADMIN); request.setLocked(true);
        var result = new AccountAccessService(users, writes).update("admin", "user", request);
        assertThat(result.role()).isEqualTo(UserEnum.ADMIN); assertThat(result.locked()).isTrue();
        verify(users, never()).save(any(User.class));
    }
    @Test void concurrentChangeDoesNotReportSuccess() {
        UserRepository users = mock(UserRepository.class);
        AdminWrites writes = mock(AdminWrites.class);
        when(users.findById("user")).thenReturn(Optional.of(User.builder().id("user").build()));
        var request = new UpdateAccountAccessRequest(); request.setRole(UserEnum.USER); request.setLocked(false);
        assertThatThrownBy(() -> new AccountAccessService(users, writes).update("admin", "user", request)).isInstanceOf(ResourceConflictException.class);
    }
    @Test void missingAccountReturns404WithoutWrite() {
        var users = mock(UserRepository.class);
        AdminWrites writes = mock(AdminWrites.class);
        assertThatThrownBy(() -> new AccountAccessService(users, writes).update("admin", "missing", new UpdateAccountAccessRequest()))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(users, never()).updateAccessIfUnchanged(any(), any(), anyBoolean(), any());
    }
}
