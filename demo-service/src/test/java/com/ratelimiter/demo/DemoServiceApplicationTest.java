package com.ratelimiter.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

@SpringBootTest
class DemoServiceApplicationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
        assertEquals(0, context.getBeanNamesForType(DataSource.class).length);
    }

    @Test
    void doesNotDependOnJpaOrRedis() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("jakarta.persistence.Entity"));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("org.springframework.data.redis.core.RedisTemplate"));
    }
}
