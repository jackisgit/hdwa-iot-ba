package com.wanda.epc;

import com.wanda.epc.device.BpdDevice;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: 热源采集
 * @author: liuruishuo
 * @create: 2024-02-27 08:24
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private BpdDevice device;// opc

    @Scheduled(cron = "0/15 * * * * ?")
    public boolean processControlData() {
        device.processData();
        return true;
    }
}
