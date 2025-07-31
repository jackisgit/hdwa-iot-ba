package com.wanda.epc.device;

import cn.hutool.json.JSONUtil;
import com.wanda.epc.config.OpcConfig;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import org.apache.commons.lang3.StringUtils;
import org.jinterop.dcom.common.JIException;
import org.jinterop.dcom.common.JISystem;
import org.jinterop.dcom.core.JIVariant;
import org.openscada.opc.lib.common.ConnectionInformation;
import org.openscada.opc.lib.da.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.PostConstruct;
import java.text.DecimalFormat;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * @program: iot_dapc
 * @description: opc通讯协议
 * @author: Liurs
 * @create: 2022-09-13 11:23
 **/
@Service
public class OpcCommunication extends BaseDevice implements DisposableBean {

    private final static Logger logger = LoggerFactory.getLogger(OpcCommunication.class);

    private static Server server;

    private Map<String, Item> itemMap;

    private Set<String> addressList = new HashSet<>();

    private Group group;

    @Autowired
    private OpcConfig opcConfig;

    @Autowired
    CommonDevice commonDevice;

    private AutoReconnectController autos = null;

    /**
     * 需要转换的点
     */
    @Value("${specialPoint: }")
    private String specialPoint;

    /**
     * 休眠
     */
    @Value("${sleep:0}")
    private Long sleep;

    /**
     * 转换值
     */
    @Value("${specialPointValue:1}")
    private String specialPointValue;

    @PostConstruct
    public Server init() {
        try {
            close();
            ConnectionInformation ci = new ConnectionInformation();
            ci.setHost(opcConfig.getHost());
            ci.setDomain(opcConfig.getDomain());
            ci.setUser(opcConfig.getUser());
            ci.setPassword(opcConfig.getPassword());
            ci.setClsid(opcConfig.getClsid());
            String progId = opcConfig.getProgId();
            if (progId != null) {
                ci.setProgId(progId);
            } else {
                ci.setClsid(opcConfig.getClsid());
            }
            server = new Server(ci, Executors.newSingleThreadScheduledExecutor());

            JISystem.setJavaCoClassAutoCollection(false);
            JISystem.setAutoRegisteration(false);
            //用于管理server的自动连接
            this.autos = new AutoReconnectController(server);
            //添加监听机制
            this.autos.addListener(new OPCAutoReconnectListener());
            //开启连接
            this.autos.connect();
            Thread.sleep(1000);
            group = server.addGroup();
            itemMap = loadAddressList();
            logger.info("[OPC采集初始化]:{} 创建Client !", ci.getHost());
            return server;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    @Override
    public boolean processData() throws InterruptedException {
        for (Map.Entry<String, Item> entry : itemMap.entrySet()) {
            Item item = entry.getValue();
            String value;
            try {
                value = readItem(item);
            } catch (JIException e) {
                logger.error("opc服务器断线,等待重连", e);
                break;
            }
            logger.info("采集到数据===================" + item.getId() + "+++++++++++++++++++" + value);
            //需要转换为1
            if (value == null && specialPoint.contains(item.getId())) {
                value = specialPointValue;
                logger.info("=特殊转换后的点位=" + item.getId() + "+++++++++++++++++++" + value);
            }
            if (StringUtils.isEmpty(value)) {
                logger.error("===================" + item.getId() + "+++++++++++++++++++点位数据采集为空");
                continue;
            }
            List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(item.getId());
            if (!CollectionUtils.isEmpty(deviceMessagesList)) {
                for (DeviceMessage deviceMessage : deviceMessagesList) {
                    deviceMessage.setValue(value);
                    commonDevice.sendMessage(deviceMessage);
                }
            }
        }
        return true;
    }

    public void manualAutoSetStatus() {
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        if (!CollectionUtils.isEmpty(keys)) {
            for (String key : keys) {
                String manualAutoSetValue = String.valueOf(redisUtil.get(key));
                String[] split = key.split("-");
                DeviceMessage deviceMessage = new DeviceMessage();
                deviceMessage.setValue(manualAutoSetValue);
                deviceMessage.setEqId(split[0]);
                deviceMessage.setParamId(Integer.valueOf(split[1]));
                deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                sendMessage(deviceMessage);
            }
        }
    }

    /**
     * 发送心跳
     */
    public void sendHeartbeat() {
        Map.Entry<String, Item> entry = itemMap.entrySet().iterator().next();
        Item item = entry.getValue();
        try {
            readItem(item);
        } catch (Exception e) {
            logger.info("opc服务器断线，执行重连操作", e);
            init();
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
    public void dispatchCommand(String meter, Integer funcid, String value, String message) {
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        commonDevice.feedback(message);
        String outParamId = deviceMessage.getOutParamId();
        Item item = itemMap.get(outParamId);
        JIVariant jiVariant = new JIVariant(value);
        try {
            Integer write = item.write(jiVariant);
            logger.info("控制指令===================" + item.getId() + "===================控制值：" + value + "===================控制结果：" + write);
        } catch (Exception e) {
            logger.info("控制失败+++++++++++++++++" + item.getId() + "++++++++++控制值：" + value);
        }
    }

    @Override
    public boolean processData(String... obj) {
        return false;
    }

    /***
     * @Description
     * @param item 点位
     * @return
     * @throws JIException
     */
    public String readItem(Item item) throws JIException {
        JIVariant jiVariant = item.read(false).getValue();
        switch (jiVariant.getType()) {
            case JIVariant.VT_I2:
                short shortValue = jiVariant.getObjectAsShort();
                return String.valueOf(shortValue);
            case JIVariant.VT_I4:
                int intValue = jiVariant.getObjectAsInt();
                return String.valueOf(intValue);
            case JIVariant.VT_I8:
                long longValue = jiVariant.getObjectAsLong();
                return String.valueOf(longValue);
            case JIVariant.VT_R4:
                float floatValue = jiVariant.getObjectAsFloat();
                return String.valueOf(new DecimalFormat("0.00").format(floatValue));
            case JIVariant.VT_R8:
                double doubleValue = jiVariant.getObjectAsDouble();
                return String.valueOf(new DecimalFormat("0.00").format(doubleValue));
            case JIVariant.VT_BOOL:
                boolean boolValue = jiVariant.getObjectAsBoolean();
                return String.valueOf(boolValue);
            case JIVariant.VT_BSTR:
                return jiVariant.getObjectAsString2();
            case JIVariant.VT_UI4:
            case JIVariant.VT_UI2:
            case JIVariant.VT_UI1:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    /**
     * 递归加载opc点位
     *
     * @param addressList
     * @return
     */
    private Map<String, Item> initItem(Set<String> addressList) throws InterruptedException {
        if (CollectionUtils.isEmpty(addressList)) {
            return null;
        }

        // 设置每批次的测点数量
        final int batchSize = 100; // 可根据实际情况调整
        Map<String, Item> resultMap = new HashMap<>();
        List<String> remainingAddresses = new ArrayList<>(addressList);

        while (!remainingAddresses.isEmpty()) {
            // 获取当前批次
            List<String> batch = remainingAddresses.stream()
                    .limit(batchSize)
                    .collect(Collectors.toList());

            try {
                // 转换数组并添加测点
                String[] itemArr = new String[batch.size()];
                batch.toArray(itemArr);
                Map<String, Item> batchResult = this.group.addItems(itemArr);

                if (batchResult != null) {
                    resultMap.putAll(batchResult);
                }

                // 移除已处理的测点
                remainingAddresses.removeAll(batch);

            } catch (Exception e) {
                if (e instanceof AddFailedException) {
                    AddFailedException exception = (AddFailedException) e;
                    Map<String, Integer> errors = exception.getErrors();
                    Set<String> failedAddresses = errors.keySet();

                    logger.error("================================OpcServer无以下测点================================");
                    logger.error(JSONUtil.toJsonStr(failedAddresses));
                    logger.error("================================OpcServer无以上测点================================");

                    // 只移除失败的测点
                    remainingAddresses.removeAll(failedAddresses);
                } else {
                    logger.error("====================加载点位异常=============", e);
                    // 对于非AddFailedException，可以选择重试或跳过当前批次
                    remainingAddresses = remainingAddresses.subList(batchSize, remainingAddresses.size());
                }
            }
            if (sleep > 0) {
                Thread.sleep(sleep);
            }
        }

        return resultMap.isEmpty() ? null : resultMap;
    }
    //private Map<String, Item> initItem(Set<String> addressList) {
    //    if (CollectionUtils.isEmpty(addressList)) {
    //        return null;
    //    }
    //    String[] itemArr = new String[addressList.size()];
    //    addressList.toArray(itemArr);
    //    try {
    //        return this.group.addItems(itemArr);
    //    } catch (Exception e) {
    //        if (e instanceof AddFailedException) {
    //            AddFailedException exception = (AddFailedException) e;
    //            Map<String, Integer> errors = exception.getErrors();
    //            Set<String> set = errors.keySet();
    //            logger.error("================================OpcServer无以下测点================================");
    //            logger.error(JSONUtil.toJsonStr(set));
    //            logger.error("================================OpcServer无以上测点================================");
    //            addressList.removeAll(set);
    //            return initItem(addressList);
    //        }
    //        logger.error("====================加载点位异常=============", e);
    //        return null;
    //    }
    //}

    /**
     * @Description 记载子系统地址到addressList
     */
    private Map<String, Item> loadAddressList() throws InterruptedException {
        Set<String> addressList = new HashSet<>(deviceParamListMap.keySet());
        return initItem(addressList);
    }


    @Override
    public void destroy() {
        logger.info("关闭opc连接");
        close();
    }

    private synchronized void close() {
        if (this.autos != null) {
            this.autos.disconnect();
        }
        if (server != null) {
            server.disconnect();
        }
        if (this.group != null) {
            try {
                this.group.clear();
            } catch (JIException e) {
                e.printStackTrace();
            }
        }
        if (!CollectionUtils.isEmpty(this.addressList)) {
            this.addressList.clear();
            this.itemMap = null;
        }
        this.autos = null;
        server = null;
        this.group = null;
    }
}
