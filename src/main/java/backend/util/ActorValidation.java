package backend.util;

import org.springframework.security.authentication.BadCredentialsException;

public final class ActorValidation {
    private ActorValidation() {}

    public static void requireActor(String actor) {
        if (actor == null || !actor.matches("\\S{1,100}"))
            throw new BadCredentialsException("Không xác định được người thao tác");
    }
}
