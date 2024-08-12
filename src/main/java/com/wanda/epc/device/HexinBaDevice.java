package com.wanda.epc.device;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.JSONPath;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import com.wanda.epc.util.HttpClientUtil;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.PostConstruct;
import java.util.*;

/**
 * @author Liurs
 * @description 和欣控制
 * @date 2023/08/28
 */
@Slf4j
@Service
public class HexinBaDevice extends BaseDevice {

    private static Logger logger = LoggerFactory.getLogger(HexinBaDevice.class);

    private Set<String> address = new HashSet<>();

    @Value("${http.getTokenUrl}")
    private String getTokenUrl;

    @Value("${http.getDataUrl}")
    private String getDataUrl;

    @Value("${http.writeDataUrl}")
    private String writeDataUrl;

    @Value("${http.appId}")
    private String appId;


    @Override
    public void sendMessage(DeviceMessage dm) {
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }

    /**
     * @description: 手动自动状态同步
     */
    public void manualAutoSetStatus() {
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        logger.info("全量同步{}个设备手自动状态", keys.size());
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
    public boolean processData() {
        String accessToken = getAccessToken();
        getRealTimeData(accessToken);
        return true;
    }

    public String getAccessToken() {
        String result = HttpClientUtil.getHttp(getTokenUrl + "?appId=" + appId + "&grant_type=authorization", null);
        String accessToken = (String) JSONPath.eval(result, "$.access_token");
        logger.info("获取token值" + accessToken);
        return accessToken;
    }

    /**
     * @description: 获取设备实时数据
     * @param: accessToken
     * @author LiuRS
     * @date: 2023/8/28 16:03
     */
    public void getRealTimeData(String accessToken) {
        try {
            HashMap<String, String> header = new HashMap<>(16);
            header.put("Token", accessToken);
            header.put("appId", appId);
            header.put("Content-Type", "application/json");
            HashMap<String, Set<String>> param = new HashMap<>(16);
            param.put("codes", address);
            ObjectMapper objectMapper = new ObjectMapper();
            String json = objectMapper.writeValueAsString(param);
            String result = HttpClientUtil.postJson(getDataUrl, null, header, json);
            JSONArray deviceData = (JSONArray) JSONPath.eval(result, "$.ResultPointObjArr");
            for (Object object : deviceData) {
                JSONObject data = (JSONObject) JSON.toJSON(object);
                List<DeviceMessage> deviceMessageList = deviceParamListMap.get(data.getString("pointId"));
                deviceMessageList.forEach(deviceMessage -> {
                    if (deviceMessage != null) {
                        deviceMessage.setValue(String.valueOf(data.getString("value")));
                        deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                        sendMessage(deviceMessage);
                        logger.info("采集到: 设备ID{}, 点位【{}】, 点位的值【{}】", deviceMessage.getEqId() + "-" + deviceMessage.getParamId(), data.getString("pointId"), data.getString("value"));
                    }
                });
            }
        } catch (Exception e) {
            logger.error("获取实时数据异常", e);
        }
    }

    /**
     * @description: 控制
     * @param: accessToken
     * @param: outParamId
     * @param: value
     * @author LiuRS
     * @date: 2023/8/28 16:03
     */
    public void writeData(String accessToken, String outParamId, Object value) {
        try {
            HashMap<String, String> header = new HashMap<>();
            header.put("Token", accessToken);
            header.put("appId", appId);
            header.put("Content-Type", "application/json");
            HashMap<String, List<Map<String, Object>>> param = new HashMap<>();
            List<Map<String, Object>> listMap = new ArrayList<>();
            HashMap<String, Object> paramPoint = new HashMap<>();
            paramPoint.put("pointId", outParamId);
            paramPoint.put("value", value);
            listMap.add(paramPoint);
            param.put("aryPoints", listMap);
            ObjectMapper objectMapper = new ObjectMapper();
            String json = objectMapper.writeValueAsString(param);
            String result = HttpClientUtil.postJson(writeDataUrl, null, header, json);
            String code = (String) JSONPath.eval(result, "$.code");
            if ("200".equals(code)) {
                logger.info("控制指令===================" + outParamId + "===================控制值：" + value + "===================控制结果：成功");
            } else {
                logger.info("控制指令===================" + outParamId + "===================控制值：" + value + "===================控制结果：失败");
            }
        } catch (Exception e) {
            logger.error("控制指令异常", e);
        }
    }

    /**
     * @Description 加载所有点位
     */
    @PostConstruct
    private void loadAddressList() {
        address.addAll(deviceParamListMap.keySet());
    }


    @Override
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws Exception {
        commonDevice.feedback(message);
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        String outParamId = deviceMessage.getOutParamId();
        String accessToken = getAccessToken();
        Object objectValue = zeroSuppression(value);
        writeData(accessToken, outParamId, objectValue);
    }

    @Override
    public boolean processData(String... obj) {
        return false;
    }

    /***
     * 将1.0 和1.00转换成1
     * @param value
     * @return
     */
    private Object zeroSuppression(String value) {
        int intValue;
        if (value.contains(".")) {
            String[] split = value.split("\\.");
            if ("0".equals(split[1]) || "00".equals(split[1])) {
                value = value.substring(0, value.indexOf("."));
                intValue = Integer.parseInt(value);
                return intValue;
            }
        }
        return value;
    }

}
