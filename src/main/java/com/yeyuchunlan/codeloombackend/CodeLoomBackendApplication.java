package com.yeyuchunlan.codeloombackend;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

@SpringBootApplication
@MapperScan("com.yeyuchunlan.codeloombackend.mapper")
@EnableAspectJAutoProxy(exposeProxy = true)//启用AspectJ自动代理
public class CodeLoomBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodeLoomBackendApplication.class, args);
    }

}
