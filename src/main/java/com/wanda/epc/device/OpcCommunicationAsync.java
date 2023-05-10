package com.wanda.epc.device;

import java.net.UnknownHostException;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.Executors;

import javax.annotation.PostConstruct;

import org.jinterop.dcom.common.JIException;
import org.jinterop.dcom.common.JISystem;
import org.jinterop.dcom.core.JIVariant;
import org.openscada.opc.dcom.da.impl.OPCServer;
import org.openscada.opc.lib.common.AlreadyConnectedException;
import org.openscada.opc.lib.common.ConnectionInformation;
import org.openscada.opc.lib.da.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import com.alibaba.fastjson.JSON;
import com.wanda.epc.common.RedisUtil;
import com.wanda.epc.config.OpcConfig;
import com.wanda.epc.constant.Common;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;

/**
 * @program: iot_dapc
 * @description: opc da通讯协议
 * @author: Liurs
 * @create: 2022-09-13 11:23
 **/
@Service
public class OpcCommunicationAsync extends BaseDevice {

    @Autowired
    RedisUtil redisUtil;

    private final static Logger logger = LoggerFactory.getLogger(OpcCommunicationAsync.class);

    private static Server server;

    private Set<String> addressList = new HashSet<>();

    @Autowired
    private OpcConfig opcConfig;

    @Autowired
    CommonDevice commonDevice;

    @Value("${epc.gcId}")
    private String gcId;

    @Value("${epc.gatewayId}")
    private String gatewayId;

    @Value("${updateRate}")
    private int updateRate;

    private AutoReconnectController autos = null;

    private AccessBase access;

    private Map<String, Item> opcItems = new HashMap<String, Item>();

    private Group group;

    private Map<String, Integer> map = new HashMap<>();

    public Server init() {
        try {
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
            server.setDefaultUpdateRate(this.updateRate);
            JISystem.setJavaCoClassAutoCollection(false);
            JISystem.setAutoRegisteration(false);
            // 用于管理server的自动连接
            this.autos = new AutoReconnectController(server);
            // 添加监听机制
            this.autos.addListener(new OPCAutoReconnectListener());
            // 开启连接
            this.autos.connect();
            group = server.addGroup();
            loadAddressList();
            logger.info("opc初始化成功");
            return server;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    @Override
    @PostConstruct
    public boolean processData() throws Exception {
        init();
        access = new Async20Access(server, updateRate, true); // 500代表刷新频率 true表示初始化是否访问
        for (String itemId : deviceParamListMap.keySet()) {
            try {
                logger.info("加载：" + itemId);
                access.addItem(itemId, new DataCallback() {
                    public void changed(Item item, ItemState itemState) {
                        if (opcItems.get(item.getId()) == null)
                            opcItems.put(item.getId(), item);
                        String value = null;
                        String outParam = item.getId();
                        JIVariant jv = itemState.getValue();
                        try {
                            int i = jv.getType();
                            if (i == 2) {
                                value = String.valueOf(jv.getObjectAsShort());
                            } else if (i == 4) {
                                value = String.valueOf(new DecimalFormat("0.00").format(jv.getObjectAsFloat()));
                            } else if (i == 5) {
                                value = String.valueOf(new DecimalFormat("0.00").format(jv.getObjectAsDouble()));
                            } else if (i == 7) {
                                value = String
                                    .valueOf(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(jv.getObjectAsDate()));
                            } else if (i == 8) {
                                value = jv.getObjectAsString2();
                            } else if (i == 11) {
                                value = String.valueOf(jv.getObjectAsBoolean());
                                if (value.equals("false")) {
                                    value = "0";
                                } else {
                                    value = "1";
                                }
                            } else if (i == 3) {
                                value = String.valueOf(jv.getObjectAsInt());
                            } else if (i == 18) {
                                value = String.valueOf(jv.getObjectAsUnsigned().getValue());
                            } else if (i == 19) {
                                value = String.valueOf(jv.getObjectAsUnsigned().getValue());
                            } else if (i == 0) {
                                try {
                                    value = String.valueOf(jv.getObjectAsUnsigned().getValue());
                                    System.out.println("i == 0 value:" + value);
                                } catch (Exception e) {
                                    logger.warn("outParam:" + outParam + ",没有取到值！");
                                }

                            }
                            if (value == null) {
                                logger.warn(" value is null");
                            } else {
                                if (value.equals("0.00")) {
                                    value = "0";
                                } else if (value.equals("1.000") || value.equals("100")) {
                                    value = "1";
                                }
                            }
                            logger.info(new Date() + item.getId() + ":" + value);
                        } catch (JIException e) {
                            logger.error("点" + outParam + ",值=" + jv + "转换为字符串错误");
                        }
                        List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(item.getId());
                        if (!CollectionUtils.isEmpty(deviceParamListMap)) {
                            for (DeviceMessage deviceMessage : deviceMessagesList) {
                                deviceMessage.setValue(value);
                                deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                                sendMessage(deviceMessage);
                                logger.info(
                                    "发送数据" + deviceMessage.getEqId() + deviceMessage.getParamId() + "值为：" + value);
                            }
                        }
                    }
                });
            } catch (Exception e) {
                logger.error("向opc增加点" + itemId + "错误:" + e.getMessage());
            }
        }
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        if (!CollectionUtils.isEmpty(keys)) {
            for (String key : keys) {
                String value = String.valueOf(redisUtil.get(key));
                String[] split = key.split("-");
                DeviceMessage deviceMessage = new DeviceMessage();
                deviceMessage.setValue(value);
                deviceMessage.setEqId(split[0]);
                deviceMessage.setParamId(Integer.valueOf(split[1]));
                deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                sendMessage(deviceMessage);
            }
        }
        // start reading
        access.bind();
        logger.info("休眠30s");
        Thread.sleep(30 * 1000);
        return true;
    }

    @Override
    public void sendMessage(DeviceMessage dm) {
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }

    public void syncRedisControl() throws JIException {
        Set<String> keys = redisUtil.scan("control." + "Pj" + gcId + "." + gatewayId + ".*");
        if (!CollectionUtils.isEmpty(keys)) {
            for (String key : keys) {
                Integer value = Integer.valueOf(String.valueOf(redisUtil.get(key)));
                if (value > 6) {
                    redisUtil.remove(key);
                } else {
                    String[] splitKey = key.split("\\.");
                    String eqId = splitKey[3];
                    Set<String> eqIdKeys = redisUtil.scan("Pj" + gcId + "." + gatewayId + "." + eqId + "*");
                    for (String eqIdKey : eqIdKeys) {
                        DeviceMessage dm =
                            JSON.parseObject(JSON.toJSONString(redisUtil.get(eqIdKey)), DeviceMessage.class);
                        String outParamId = dm.getOutParamId();
                        Item item = this.opcItems.get(outParamId);
                        try {
                            String valueP = readItem(item);
                            List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(item.getId());
                            if (!CollectionUtils.isEmpty(deviceParamListMap)) {
                                for (DeviceMessage deviceMessage : deviceMessagesList) {
                                    deviceMessage.setValue(valueP);
                                    deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                                    commonDevice.sendMessage(deviceMessage);
                                    logger.info("控制点为发送数据" + deviceMessage.getEqId() + deviceMessage.getParamId()
                                        + "值为：" + value);
                                }
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                    value++;
                    redisUtil.set("control." + "Pj" + gcId + "." + gatewayId + "." + eqId, value);
                }
            }
        }
    }

    @Override
    @Async
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws Exception {
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        if (deviceMessage != null) {
            String outParamId = deviceMessage.getOutParamId();
            Item item = this.opcItems.get(outParamId);
            JIVariant jiVariant = new JIVariant(value);
            synchronized (this) {
                logger.info("开始下发控制指令===================" + item.getId() + "+++++++++++++++++++值" + value);
                Integer write = null;
                try {
                    write = item.write(jiVariant);
                } catch (Exception e) {
                    if ("An internal error occurred. [0x8001FFFF]".equals(e.getMessage())) {
                        logger.info("连接中断，重新连接");
                        server.connect();
                        logger.info("连接中断，重新连接成功");
                        Thread.sleep(3000);
                    }
                    write = item.write(jiVariant);
                }
                logger.info("控制指令下发结束===================" + item.getId() + "+++++++++++++++++++值" + value
                    + "-------------------控制结果" + write);
            }
            redisUtil.set("control." + "Pj" + gcId + "." + gatewayId + "." + meter, 0);

            // 反馈到iot-project
            commonDevice.feedback(message);

        }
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
                return String.valueOf(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    @Override
    public boolean processData(String... obj) {
        return false;
    }

    /**
     * @Description 记载子系统地址到outParamMap
     */
    private void loadAddressList() {
        for (String outParamId : deviceParamListMap.keySet()) {
            addressList.add(outParamId);
        }
    }

    /**
     * 获取基本类型 Class Name
     *
     * @param type String Type, short/int/long/float/double/boolean/string
     * @return Class Name
     */
    public static String getTypeClassName(String type) {
        String className = "java.lang.String";
        switch (type.toLowerCase()) {
            case Common.ValueType.SHORT:
                className = "java.lang.Short";
                break;
            case Common.ValueType.INT:
                className = "java.lang.Integer";
                break;
            case Common.ValueType.LONG:
                className = "java.lang.Long";
                break;
            case Common.ValueType.FLOAT:
                className = "java.lang.Float";
                break;
            case Common.ValueType.DOUBLE:
                className = "java.lang.Double";
                break;
            case Common.ValueType.BOOLEAN:
                className = "java.lang.Boolean";
                break;
            default:
                break;
        }
        return className;
    }

}
