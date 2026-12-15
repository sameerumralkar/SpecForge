package dev.specbuilder;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Arrays;
import java.util.Map;

@SpringBootApplication
public class SpecBuilderBackendApplication {

	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(SpecBuilderBackendApplication.class);
		if (copyMode(args)) {
			// Copying a database (storage.DatabaseCopyRunner): no web server, no sample project, no browser.
			app.setDefaultProperties(Map.of("spring.main.web-application-type", "none", "specbuilder.seed-sample", "false",
					"specforge.open-browser", "false"));
		}
		app.run(args);
	}

	static boolean copyMode(String[] args) {
		return Arrays.stream(args).anyMatch(a -> a.startsWith("--specforge.copy-from.url="))
				|| System.getProperty("specforge.copy-from.url") != null || System.getenv("SPECFORGE_COPY_FROM_URL") != null;
	}

}
