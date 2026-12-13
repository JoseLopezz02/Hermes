package com.github.joselopezz02.gateway.logging.adapter.db;

import com.github.joselopezz02.gateway.logging.SystemLogModel;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SystemLogRepository {

    private final JdbcClient jdbcClient;

    public SystemLogRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void save(SystemLogModel model) {
         jdbcClient.sql("""
                        INSERT INTO system_log (log_level, reason, source, message, exception_type, stack_trace) 
                             VALUES (:level, :reason, :source, :message, :exception_type, :stack_trace)
                        """)
                .param("level", model.level().name())
                .param("reason", model.reason().name())
                .param("source", model.source())
                .param("message", model.message())
                .param("exception_type", model.exceptionType())
                .param("stack_trace", model.stackTrace())
                .update();
    }
}
