package cn.edu.dental.shared;

import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.dao.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);
    private final ErrorResponses errors;
    public ApiExceptionHandler(ErrorResponses errors) { this.errors=errors; }
    @ExceptionHandler(ApiException.class)
    void business(ApiException e,HttpServletRequest req,HttpServletResponse res) throws IOException { errors.write(req,res,e); }
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    void missing(Exception e,HttpServletRequest req,HttpServletResponse res) throws IOException { errors.write(req,res,ApiException.missing()); }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentNotValidException.class,MissingServletRequestParameterException.class,MissingRequestHeaderException.class,MethodArgumentTypeMismatchException.class})
    void invalid(Exception e,HttpServletRequest req,HttpServletResponse res) throws IOException { errors.write(req,res,ApiException.invalid("请求字段不符合要求，请检查后重试")); }
    @ExceptionHandler(DataIntegrityViolationException.class)
    void conflict(Exception e,HttpServletRequest req,HttpServletResponse res) throws IOException {
        Throwable cause=e;
        while(cause!=null) {
            if(cause instanceof java.sql.SQLException sql && "23P01".equals(sql.getSQLState())) {
                if(cause instanceof org.postgresql.util.PSQLException pg && pg.getServerErrorMessage()!=null) {
                    String constraint=pg.getServerErrorMessage().getConstraint();
                    if ("appointment_patient_time_exclusion".equals(constraint)) {
                        errors.write(req,res,new ApiException(409,"PATIENT_TIME_CONFLICT","您已有重叠时间的预约，请先调整已有安排"));return;
                    }
                    if ("slot_chair_time_exclusion".equals(constraint)) {
                        errors.write(req,res,new ApiException(409,"CHAIR_TIME_CONFLICT","该牙椅在此时段已被占用，请选择其他牙椅"));return;
                    }
                }
                errors.write(req,res,new ApiException(409,"DOCTOR_TIME_CONFLICT","该医生已有重叠时间安排，请选择其他时间"));return;
            }
            cause=cause.getCause();
        }
        errors.write(req,res,new ApiException(409,"INVALID_TRANSITION","数据状态已变化，请刷新后重试"));
    }
    @ExceptionHandler(Exception.class)
    void unavailable(Exception e,HttpServletRequest req,HttpServletResponse res) throws IOException {
        Throwable root=e;while(root.getCause()!=null)root=root.getCause();
        String state=root instanceof java.sql.SQLException sql?sql.getSQLState():"none";
        LOG.error("Request {} failed: type={}, cause={}, sqlState={}, source={}",errors.requestId(req),e.getClass().getSimpleName(),root.getClass().getSimpleName(),state,e.getStackTrace().length==0?"unknown":e.getStackTrace()[0]);
        errors.write(req,res,new ApiException(503,"TEMPORARILY_UNAVAILABLE","服务暂时不可用，请稍后重试"));
    }
}
