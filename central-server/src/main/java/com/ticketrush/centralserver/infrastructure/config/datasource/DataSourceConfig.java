package com.ticketrush.centralserver.infrastructure.config.datasource;

import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import com.zaxxer.hikari.HikariDataSource;

@Configuration
public class DataSourceConfig {

	@Bean
	@ConfigurationProperties(prefix = "app.datasource.master")
	public DataSourceProperties masterDataSourceProperties() {
		return new DataSourceProperties();
	}

	@Bean
	public DataSource masterDataSource() {
		return hikariDataSource(masterDataSourceProperties(), "master");
	}

	@Bean
	@ConfigurationProperties(prefix = "app.datasource.slave1")
	public DataSourceProperties slave1DataSourceProperties() {
		return new DataSourceProperties();
	}

	@Bean
	public DataSource slave1DataSource() {
		return hikariDataSource(slave1DataSourceProperties(), "slave1");
	}

	@Bean
	@ConfigurationProperties(prefix = "app.datasource.slave2")
	public DataSourceProperties slave2DataSourceProperties() {
		return new DataSourceProperties();
	}

	@Bean
	public DataSource slave2DataSource() {
		return hikariDataSource(slave2DataSourceProperties(), "slave2");
	}

	@Bean
	@Primary
	public DataSource routingDataSource() {
		RoutingDataSource routingDataSource = new RoutingDataSource();

		Map<Object, Object> targetDataSources = new HashMap<>();

		targetDataSources.put(DataSourceType.MASTER, masterDataSource());
		targetDataSources.put(DataSourceType.SLAVE, slave1DataSource());

		routingDataSource.setTargetDataSources(targetDataSources);
		routingDataSource.setDefaultTargetDataSource(masterDataSource());

		return routingDataSource;
	}

	/*
	HikariCP 풀 이름을 지정해 hikaricp_connections_*{pool="master|slave1|slave2"} 지표로 DB별 커넥션 상태를 구분한다.
	 */
	private DataSource hikariDataSource(DataSourceProperties properties, String poolName) {
		HikariDataSource dataSource = properties
			.initializeDataSourceBuilder()
			.type(HikariDataSource.class)
			.build();
		dataSource.setPoolName(poolName);
		return dataSource;
	}

}
