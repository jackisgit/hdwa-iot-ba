package com.wanda.epc;

import com.wanda.epc.device.OpcCommunication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;


@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private OpcCommunication device;

    @Scheduled(cron = "${epc.cron:0/15 * * * * ?}")
    public boolean process() throws Exception {
        device.processData();
        return true;
    }

    //@Scheduled(cron = "0 */3 * * * ?")
    public boolean processManualAutoSet() throws Exception {
        device.manualAutoSetStatus();
        return true;
    }
}
