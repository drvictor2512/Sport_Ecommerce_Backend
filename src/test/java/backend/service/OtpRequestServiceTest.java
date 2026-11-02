package backend.service;

import backend.dto.user.RegisterRequest;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OtpRequestServiceTest {
    @Test void acknowledgementDoesNotWaitForAccountLookupOrEmail() {
        UserService users = mock(UserService.class); TaskExecutor executor = mock(TaskExecutor.class);
        var service = new OtpRequestService(users, executor);
        service.forgot("unknown@example.com"); service.resend("pending@example.com"); service.register(new RegisterRequest());
        verify(executor, times(3)).execute(any(Runnable.class));
        verifyNoInteractions(users);
    }

    @Test void unknownAccountAndDeliveryFailureNeverEscapeTheWorker() {
        UserService users = mock(UserService.class);
        doThrow(new IllegalArgumentException("private-account-information")).when(users).forgotPassword(anyString());
        var service = new OtpRequestService(users, Runnable::run);
        assertThatCode(() -> service.forgot("unknown@example.com")).doesNotThrowAnyException();
    }

    @Test void boundedQueueRejectionIsNotAcknowledgedAsAccepted() {
        TaskExecutor executor = mock(TaskExecutor.class);
        doThrow(new TaskRejectedException("full")).when(executor).execute(any(Runnable.class));
        var service = new OtpRequestService(mock(UserService.class), executor);
        assertThatThrownBy(() -> service.forgot("user@example.com")).isInstanceOf(TaskRejectedException.class);
    }
}
