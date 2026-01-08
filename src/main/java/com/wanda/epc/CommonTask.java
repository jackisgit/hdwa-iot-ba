package com.wanda.epc;

import com.wanda.epc.device.BacnetCommunication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: ba采集
 * @author: liuruishuo
 * @create: 2023-10-23 09:18
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private BacnetCommunication device;

    /**
     * 是否上传手自动数据
     */
    @Value("${upLoadManualAutoSet:true}")
    private boolean upLoadManualAutoSet;

    @Scheduled(cron = "${epc.cron:0/45 * * * * ?}")
    public void process() {
        device.processData();
    }

    @Scheduled(cron = "0 0/3 * * * ?")
    public void syncManualAutoSetStatus() {
        if (upLoadManualAutoSet) {
            device.manualAutoSetStatus();
        }
    }

}
