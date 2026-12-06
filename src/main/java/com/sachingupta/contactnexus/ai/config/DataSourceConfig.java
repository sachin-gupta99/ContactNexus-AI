package com.sachingupta.contactnexus.ai.config;

import com.sachingupta.contactnexus.ai.service.ParameterStoreService;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

/**
 * DataSources for the vector store, built from credentials in Parameter Store.
 *
 * <p>The app uses a small Hikari pool on Neon's pooled endpoint. Flyway gets its own
 * unpooled DataSource on the direct endpoint, used only while migrating at startup.
 * Neither connects until first use.
 */
@Configuration
@EnableConfigurationProperties(DatabaseProperties.class)
public class DataSourceConfig {

    @Bean
    @Primary
    public HikariDataSource dataSource(DatabaseProperties db, ParameterStoreService parameterStore) {
        HikariDataSource ds = new HikariDataSource();
        ds.setPoolName("contactnexus-ai");
        ds.setJdbcUrl(parameterStore.getParameterValue(db.url()));
        ds.setUsername(parameterStore.getParameterValue(db.username()));
        ds.setPassword(parameterStore.getParameterValue(db.password()));
        // One free Render instance; Neon's pooler does the fan-in.
        ds.setMaximumPoolSize(5);
        ds.setMinimumIdle(0);
        return ds;
    }

    @Bean
    @FlywayDataSource
    public DataSource flywayDataSource(DatabaseProperties db, ParameterStoreService parameterStore) {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setUrl(parameterStore.getParameterValue(db.directUrl()));
        ds.setUsername(parameterStore.getParameterValue(db.username()));
        ds.setPassword(parameterStore.getParameterValue(db.password()));
        return ds;
    }
}
