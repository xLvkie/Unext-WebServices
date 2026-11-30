package com.nextworks.unextwebservices.service;

import com.nextworks.unextwebservices.entity.User;
import org.springframework.stereotype.Component;

@Component
public class AgentUserContext {

    private static final ThreadLocal<User> CURRENT = new ThreadLocal<>();

    public void set(User user) {
        CURRENT.set(user);
    }

    public User get() {
        return CURRENT.get();
    }

    public void clear() {
        CURRENT.remove();
    }
}
