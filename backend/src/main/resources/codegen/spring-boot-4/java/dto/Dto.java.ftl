<#import "/lib/java.ftl" as j>
package ${project.dtoPackage};

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

<#if item.record>
/**
<#if item.description??>
 * ${j.doc(item.description)}
 *
</#if>
<#list item.fields as f>
 * @param ${f.name}<#if f.description??> ${j.doc(f.description)}</#if>
</#list>
 */
public record ${item.className}(<#list item.fields as f>
<#list f.annotations as a>
        ${a}
</#list>
        ${f.javaType} ${f.name}<#sep>,</#sep></#list>) {
<#list item.fields as f>

    /** A copy with a different ${f.name}. */
    public ${item.className} ${f.with}(${f.plainType} ${f.name}) {
        return new ${item.className}(<#list item.fields as g>${g.name}<#sep>, </#sep></#list>);
    }
</#list>
}
<#else>
<#if item.description??>
/** ${j.doc(item.description)} */
</#if>
public class ${item.className} {
<#list item.fields as f>

<#if f.description??>
    /** ${j.doc(f.description)} */
</#if>
<#list f.annotations as a>
    ${a}
</#list>
    private ${f.javaType} ${f.name};
</#list>

    public ${item.className}() {
    }
<#list item.fields as f>

    public ${f.plainType} ${f.getter()}() {
        return ${f.name};
    }

    public void ${f.setter()}(${f.plainType} ${f.name}) {
        this.${f.name} = ${f.name};
    }
</#list>
}
</#if>
