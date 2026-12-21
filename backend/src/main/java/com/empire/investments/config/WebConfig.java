package com.empire.investments.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.nio.file.Paths;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.upload.dir:./uploads}")
    private String uploadDir;

    private final com.empire.investments.audit.AuditInterceptor audit;

    public WebConfig(com.empire.investments.audit.AuditInterceptor audit) {
        this.audit = audit;
    }

    /** Audit log: what every user does through the API. */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(audit).addPathPatterns("/api/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Uploaded media files — use absolute path so it works regardless of working directory
        String absoluteUploadDir = Paths.get(uploadDir).toAbsolutePath().toString();
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations("file:" + absoluteUploadDir + "/");

        // The app's program files: their names change with every build, so browsers may keep them for a year
        // (pages and sw.js below are still checked on every visit, so a deploy shows at once)
        registry.addResourceHandler("/_next/static/**")
                .addResourceLocations("classpath:/static/_next/static/")
                .setCacheControl(CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePublic().immutable());

        // Next.js static export — each route has its own subdirectory index.html.
        // Resolution order for a request path like /login:
        //   1. static/login        (exact file, e.g. a .js chunk)
        //   2. static/login/index.html  (Next.js page for that route)
        //   3. static/index.html   (fallback for unknown paths)
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String resourcePath, Resource location)
                            throws IOException {
                        // 1. Exact file match (JS, CSS, images, fonts, etc.)
                        Resource resource = location.createRelative(resourcePath);
                        if (resource.exists() && resource.isReadable()) {
                            return resource;
                        }
                        // 2. Next.js page: path/index.html
                        Resource pageIndex = location.createRelative(
                                resourcePath.endsWith("/")
                                        ? resourcePath + "index.html"
                                        : resourcePath + "/index.html");
                        if (pageIndex.exists() && pageIndex.isReadable()) {
                            return pageIndex;
                        }
                        // 3. Root fallback (404 page or unknown client-side routes)
                        return location.createRelative("index.html");
                    }
                });
    }
}
