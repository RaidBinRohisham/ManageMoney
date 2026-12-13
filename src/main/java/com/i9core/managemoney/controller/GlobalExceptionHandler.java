package com.i9core.managemoney.controller;

import com.i9core.managemoney.service.BusinessException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public String handle(BusinessException e, Model model) {
        model.addAttribute("message", e.getMessage());
        return "error/business";
    }
}
