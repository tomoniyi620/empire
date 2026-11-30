package com.empire.investments.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.nio.file.Paths;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.upload.dir:./uploads}")
    private String uploadDir;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Uploaded media files — use absolute path so it works regardless of working directory
        String absoluteUploadDir = Paths.get(uploadDir).toAbsolutePath().toString();
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations("file:" + absoluteUploadDir + "/");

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
