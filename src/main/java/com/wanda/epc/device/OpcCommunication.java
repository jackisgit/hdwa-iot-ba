package com.wanda.epc.device;

import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import com.wanda.epc.xunrao.vo.OPCData;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jinterop.dcom.common.JIException;
import org.openscada.opc.lib.da.AddFailedException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@Slf4j
public class OpcCommunication extends BaseDevice implements DisposableBean {


    @Autowired
    private CommonDevice commonDevice;

    @Autowired
    private SOAPClientDevice soapClientDevice;

    @Override
    public boolean processData() throws Exception {
        List<OPCData> opcDataList = soapClientDevice.loadData();

        if (opcDataList.size() > 0) {
            deviceParamListMap.forEach((s, deviceMessages) -> {
                String newValue = "";
                for (OPCData opcData : opcDataList) {
                    if (StringUtils.equals(opcData.getOPCName(), s)) {
                        String value = opcData.getOPCValue();
                        switch (value) {
                            case "true":
                                newValue = "1";
                                break;
                            case "false":
                                newValue = "0";
                                break;
                            default:
                                //如果小数点超过2位就截取2位
                                BigDecimal bigDecimal = new BigDecimal(value);
                                if (bigDecimal.scale() > 2) {
                                    newValue = bigDecimal.setScale(2, RoundingMode.HALF_UP).toString();
                                } else {
                                    newValue = value;
                                }
                                break;
                        }
                        log.warn("========采集点位数据:{}，采集值:{},转换后的:{}", s, value, newValue);
                        break;
                    }
                }

                if (!CollectionUtils.isEmpty(deviceMessages)) {
                    for (DeviceMessage deviceMessage : deviceMessages) {
                        deviceMessage.setValue(newValue);
                        sendMessage(deviceMessage);
                    }
                }
            });
        }
        return true;
    }

    public void manualAutoSetStatus() {
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        log.info("全量同步{}个设备手自动状态", keys.size());
        if (!CollectionUtils.isEmpty(keys)) {
            for (String key : keys) {
                String manualAutoSetValue = String.valueOf(redisUtil.get(key));
                String[] split = key.split("-");
                DeviceMessage deviceMessage = new DeviceMessage();
                deviceMessage.setValue(manualAutoSetValue);
                deviceMessage.setEqId(split[0]);
                deviceMessage.setParamId(Integer.valueOf(split[1]));
                deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                commonDevice.sendAllMessage(deviceMessage);
            }
        }
    }


    @Override
    public void sendMessage(DeviceMessage dm) {
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }


    @Override
    @Async
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws JIException, AddFailedException {
        commonDevice.feedback(message);
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        String outParamId = deviceMessage.getOutParamId();
        List<OPCData> dataList = new ArrayList<>();
        OPCData opcData = new OPCData();
        opcData.setOPCName(outParamId);
        opcData.setOPCValue(value);
        dataList.add(opcData);
        try {
            soapClientDevice.write(dataList);
            log.info("控制指令===================" + outParamId + "===================控制值：" + value);
        } catch (Exception e) {
            log.error("控制失败+++++++++++++++++" + outParamId + "++++++++++控制值：" + value);
        }
    }

    @Override
    public boolean processData(String... obj) throws Exception {
        return false;
    }

    @Override
    public void destroy() {
    }
}
