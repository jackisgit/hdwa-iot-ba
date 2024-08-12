package com.wanda.epc;

import com.wanda.epc.device.HexinBaDevice;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: 和新ba采集
 * @author: liuruishuo
 * @create: 2023-08-28 15:55
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private HexinBaDevice device;

    @Scheduled(cron = "0/15 * * * * ?")
    public boolean processControlData() {
        return device.processData();
    }


    @Scheduled(cron = "0 */3 * * * ?")
    public void processManualAutoSet() {
        device.manualAutoSetStatus();
    }


}
