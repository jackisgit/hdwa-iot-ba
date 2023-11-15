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
import javax.annotation.PostConstruct;
import javax.swing.text.html.ObjectView;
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

    @Override
    public boolean processData(){
        String accessToken = getAccessToken();
        getRealTimeData(accessToken);
        return true;
    }

    public String getAccessToken() {
        String result = HttpClientUtil.getHttp(getTokenUrl + "?appId="+appId+"&grant_type=authorization", null);
        String accessToken = (String) JSONPath.eval(result, "$.access_token");
        logger.info("获取token值"+accessToken);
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
            HashMap<String, String> header = new HashMap<>();
            header.put("Token",accessToken);
            header.put("appId",appId);
            header.put("Content-Type","application/json");
            HashMap<String, Set<String>> param = new HashMap<>();
            param.put("codes",address);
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
                        logger.info("采集到: 设备ID{}, 点位【{}】, 点位的值【{}】", deviceMessage.getEqId()+"-"+deviceMessage.getParamId() ,data.getString("pointId"), data.getString("value"));
                    }
                });
            }
        }catch (Exception e){
            e.getMessage();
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
            header.put("Token",accessToken);
            header.put("appId",appId);
            header.put("Content-Type","application/json");
            HashMap<String, List<Map<String, Object>>> param = new HashMap<>();
            List<Map<String, Object>> listMap = new ArrayList<>();
            HashMap<String, Object> paramPoint = new HashMap<>();
            paramPoint.put("pointId" ,outParamId);
            paramPoint.put("value" ,value);
            listMap.add(paramPoint);
            param.put("aryPoints" ,listMap);
            ObjectMapper objectMapper = new ObjectMapper();
            String json = objectMapper.writeValueAsString(param);
            String result = HttpClientUtil.postJson(writeDataUrl, null, header, json);
            String code = (String) JSONPath.eval(result, "$.code");
            if (code.equals("200")){
                logger.info("控制指令==================="+outParamId+"===================控制值："+value+"===================控制结果：成功");
            }else {
                logger.info("控制指令==================="+outParamId+"===================控制值："+value+"===================控制结果：失败");
            }
        }catch (Exception e){
            e.getMessage();
        }
    }

    /**
     * @Description 加载所有点位
     */
    @PostConstruct
    private void loadAddressList() {
        for (String outParamId : deviceParamListMap.keySet()) {
            address.add(outParamId);
        }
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
   private  Object  zeroSuppression(String value){
       Integer intValue ;
        if (value.indexOf(".")!=-1){
            String[] split = value.split("\\.");
            if (split[1].equals("0") || split[1].equals("00")){
                value = value.substring(0, value.indexOf("."));
                intValue = Integer.valueOf(value);
                return intValue;
            }
        }
        return value;
   }

}
