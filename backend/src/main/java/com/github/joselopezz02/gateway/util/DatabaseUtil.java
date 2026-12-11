package com.github.joselopezz02.gateway.util;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class DatabaseUtil {

    private final JdbcClient jdbcClient;

    public DatabaseUtil(JdbcClient jdbcClient){
        this.jdbcClient = jdbcClient;
    }

    public void prepareStatement(String sql, List<Object> binds){
        // here prepare statement to execute it DB and append bind if they are provided
        // that will return the output or .quer() result, so based on that call it where is need it
        // and build the dto response or the object need to on that logic
    }
}
