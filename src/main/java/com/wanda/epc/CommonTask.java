package com.wanda.epc;

import com.wanda.epc.device.OpcUaCommunication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: ba采集
 * @author: liuruishuo
 * @create: 2022-11-08 17:07
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private OpcUaCommunication device;// opc

    /*
     * 是否上传手自动数据
     */
    @Value("${upLoadManualAutoSet:true}")
    private boolean upLoadManualAutoSet;

    @Scheduled(cron = "0 */3 * * * ?")
    public boolean processManualAutoSet() {
        if (upLoadManualAutoSet) {
            device.manualAutoSetStatus();
        }
        return true;
    }
}
