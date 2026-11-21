package backend.llegoya.entregas;

import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PostgresConnectionIT {

    @Autowired
    private DataSource dataSource;

    @Test
    void connectsWithTheApplicationRoleInItsOwnSchema() throws SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT current_database(), current_user, current_schema()")) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString(1)).isEqualTo("llegoya_db");
            assertThat(result.getString(2)).isEqualTo("entregas_app");
            assertThat(result.getString(3)).isEqualTo("entregas");
        }
    }
}
