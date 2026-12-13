package com.github.joselopezz02.gateway.logging;

import com.github.joselopezz02.gateway.logging.adapter.db.SystemLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SystemLogWriter {
    private final SystemLogRepository systemLogRepository;

    public SystemLogWriter(SystemLogRepository systemLogRepository) {
        this.systemLogRepository = systemLogRepository;
    }

    /**
     * REQUIRES_NEW because warnings and errors are almost always raised inside a
     * transaction that is about to roll back. Joining that transaction would roll
     * the log row back with it and destroy exactly the evidence we wanted to keep.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(SystemLogModel systemLog) {
        systemLogRepository.save(systemLog);
    }
}
