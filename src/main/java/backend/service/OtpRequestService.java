package backend.service;

import backend.dto.user.RegisterRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

/** HTTP returns the same acknowledgement before account lookup, hashing or email delivery. */
@Slf4j
@Service
public class OtpRequestService {
    private final UserService users;
    private final TaskExecutor executor;

    public OtpRequestService(UserService users, @Qualifier("otpExecutor") TaskExecutor executor) {
        this.users = users;
        this.executor = executor;
    }

    public void register(RegisterRequest request) { submit(() -> users.register(request)); }
    public void resend(String email) { submit(() -> users.resendRegister(email)); }
    public void forgot(String email) { submit(() -> users.forgotPassword(email)); }

    private void submit(Runnable action) {
        executor.execute(() -> {
            try { action.run(); }
            catch (Exception e) {
                // No recipient, OTP, provider response or stack trace containing request data.
                log.warn("OTP request was not delivered/completed; retry through the resend flow");
            }
        });
    }
}
