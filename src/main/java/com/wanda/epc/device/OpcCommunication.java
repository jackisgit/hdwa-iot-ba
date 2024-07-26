package com.wanda.epc.device;

import cn.hutool.json.JSONUtil;
import com.wanda.epc.config.OpcConfig;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import org.apache.commons.lang3.StringUtils;
import org.jinterop.dcom.common.JIException;
import org.jinterop.dcom.common.JISystem;
import org.jinterop.dcom.core.JIVariant;
import org.openscada.opc.dcom.list.ClassDetails;
import org.openscada.opc.lib.common.ConnectionInformation;
import org.openscada.opc.lib.da.*;
import org.openscada.opc.lib.list.Categories;
import org.openscada.opc.lib.list.Category;
import org.openscada.opc.lib.list.ServerList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.PostConstruct;
import java.text.DecimalFormat;
import java.util.*;
import java.util.concurrent.Executors;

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

    private Item[] items = null;

    private Set<String> addressList = new HashSet<>();

    private Group group;

    @Autowired
    private OpcConfig opcConfig;

    @Autowired
    CommonDevice commonDevice;

    private AutoReconnectController autos = null;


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
            showAllOPCServer(opcConfig.getHost(), opcConfig.getUser(), opcConfig.getPassword(), opcConfig.getDomain());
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
            loadAddressList();
            logger.info("[OPC采集初始化]:{} 创建Client !", ci.getHost());
            return server;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    /***
     * @param host
     * @param user
     * @param password
     * @param domain
     * @Description 获取Clsid
     */
    public void showAllOPCServer(String host, String user, String password, String domain) {
        try {
            ServerList serverList = new ServerList(host, user, password, domain);
            Collection<ClassDetails> detailList = serverList.listServersWithDetails(new Category[]{Categories.OPCDAServer10, Categories.OPCDAServer20}, new Category[]{});
            for (ClassDetails details : detailList) {
                logger.info("ClsId=" + details.getClsId() + ",ProgId=" + details.getProgId() + ",Description=" + details.getDescription());
            }
        } catch (Exception e) {
            logger.error(e.getMessage());
        }
    }

    @Override
    public boolean processData() throws Exception {
        //加入采集点
        if (this.items == null || this.items.length == 0) {
            initItem();
            //移除组
            server.removeGroup(group, true);
            if (addressList.size() == 0) {
                logger.info("========================采集测点在OPCServer全部没有=========================");
            }
            return false;
        } else {
            Map<Item, ItemState> read = this.group.read(true, items);
            for (Map.Entry<Item, ItemState> entry : read.entrySet()) {
                Item item = entry.getKey();
                JIVariant jiVariant = entry.getValue().getValue();
                String value = readItem(jiVariant);
                logger.info("==================={}+++++++++++++++++++{}+++++++++++++++++点位类型{}", item.getId(), value, jiVariant.getType());
                if (StringUtils.isEmpty(value)) {
                    logger.info("===================" + item.getId() + "+++++++++++++++++++点位数据采集为空");
                    continue;
                }
                List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(item.getId());
                if (!CollectionUtils.isEmpty(deviceMessagesList)) {
                    for (DeviceMessage deviceMessage : deviceMessagesList) {
                        deviceMessage.setValue(value);
                        sendMessage(deviceMessage);
                    }
                }
            }
            return true;
        }
    }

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

    /**
     * 发送心跳
     */
    public void sendHeartbeat() {
        if (items == null || items.length == 0) {
            logger.error("items没有数据，无法测试连接");
            return;
        }
        Item item = items[0];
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
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws JIException, AddFailedException {
        commonDevice.feedback(message);
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        String outParamId = deviceMessage.getOutParamId();
        Item item = group.addItem(outParamId);
        JIVariant jiVariant = new JIVariant(value);
        try {
            Integer write = item.write(jiVariant);
            logger.info("控制指令===================" + item.getId() + "===================控制值：" + value + "===================控制结果：" + write);
        } catch (Exception e) {
            logger.info("控制失败+++++++++++++++++" + item.getId() + "++++++++++控制值：" + value);
        }
    }

    @Override
    public boolean processData(String... obj) throws Exception {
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
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI2:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI1:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    /***
     * @Description
     * @param jiVariant
     * @return
     * @throws JIException
     */
    public String readItem(JIVariant jiVariant) throws JIException {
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
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI2:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI1:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    /**
     * @param itemIds
     * @return
     * @throws JIException
     * @throws AddFailedException
     * @Description String数组转换成Item数组
     */
    public Item[] addItemsByGroup(String[] itemIds) throws Exception {
        Map<String, Item> itemMap = this.group.addItems(itemIds);
        int arrLength = itemMap.size();
        Item[] items = new Item[arrLength];
        int index = 0;
        for (Map.Entry<String, Item> entry : itemMap.entrySet()) {
            if (index >= arrLength) {
                break;
            }
            Item value = entry.getValue();
            items[index] = value;
            index++;
        }
        return items;
    }

    private boolean initItem() {
        if (addressList != null && addressList.size() > 0) {
            String[] itemArr = new String[addressList.size()];
            addressList.toArray(itemArr);
            try {
                items = addItemsByGroup(itemArr);
            } catch (Exception e) {
                if (e instanceof AddFailedException) {
                    AddFailedException exception = (AddFailedException) e;
                    Map<String, Integer> errors = exception.getErrors();
                    Set<String> set = errors.keySet();
                    logger.info("================================OpcServer无以下测点================================");
                    logger.info(JSONUtil.toJsonStr(set));
                    logger.info("================================OpcServer无以上测点================================");
                    addressList.removeAll(set);
                    return true;
                } else {
                    logger.error("点位初始化出现其它异常", e);
                }
                return false;
            }
        }
        return true;
    }

    /**
     * @Description 记载子系统地址到addressList
     */
    private void loadAddressList() {
        addressList.addAll(deviceParamListMap.keySet());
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
            this.items = null;
        }
        this.autos = null;
        server = null;
        this.group = null;
    }
}
