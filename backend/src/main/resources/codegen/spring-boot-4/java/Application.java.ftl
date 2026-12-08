package ${project.basePackage};

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
<#if model.libraries.cache>
import org.springframework.cache.annotation.EnableCaching;
</#if>

@SpringBootApplication
<#if model.libraries.cache>
@EnableCaching
</#if>
public class ${project.appClass} {

    public static void main(String[] args) {
        SpringApplication.run(${project.appClass}.class, args);
    }
}
