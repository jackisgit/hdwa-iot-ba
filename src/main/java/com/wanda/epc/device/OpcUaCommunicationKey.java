package com.wanda.epc.device;

import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.api.config.OpcUaClientConfig;
import org.eclipse.milo.opcua.sdk.client.api.identity.AnonymousProvider;
import org.eclipse.milo.opcua.sdk.client.api.identity.IdentityProvider;
import org.eclipse.milo.opcua.sdk.client.api.identity.UsernameProvider;
import org.eclipse.milo.opcua.sdk.client.subscriptions.ManagedDataItem;
import org.eclipse.milo.opcua.sdk.client.subscriptions.ManagedSubscription;
import org.eclipse.milo.opcua.stack.client.DiscoveryClient;
import org.eclipse.milo.opcua.stack.client.security.ClientCertificateValidator;
import org.eclipse.milo.opcua.stack.core.BuiltinDataType;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.*;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UByte;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UInteger;
import org.eclipse.milo.opcua.stack.core.types.enumerated.TimestampsToReturn;
import org.eclipse.milo.opcua.stack.core.types.structured.EndpointDescription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.PostConstruct;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ExecutionException;

/**
 * @program: iot_dapc
 * @description: opc通讯协议
 * @author: Liurs
 * @create: 2022-09-13 11:23
 **/
@Slf4j
@Service
public class OpcUaCommunicationKey extends BaseDevice {

    @Autowired
    CommonDevice commonDevice;

    /**
     * 身份验证
     */
    private static IdentityProvider identityProvider;

    /**
     * 端点URL
     */
    @Value("${opc.endPointUrl}")
    private String endPointUrl;

    /**
     * 数据类型
     */
    @Value("${opc.dataType:}")
    private Integer dataType;

    /**
     * 用户名
     */
    @Value("${opc.user:}")
    private String user;

    /**
     * 密码
     */
    @Value("${opc.password:}")
    private String password;

    /**
     * 命名空间
     */
    @Value("${opc.namespaceIndex:2}")
    private Integer namespaceIndex;


    private static OpcUaClient opcClient;

    /***
     * 存放已加载的nodeId
     */
    private Map<String, NodeId> nodeIdParam = new HashMap<>();

    /***
     * 批量定于nodeId
     */
    private List<NodeId> nodeIdList = new ArrayList<>();

    /***
     * 启动时初始化 opcClient
     * @return
     */
    @PostConstruct
    public OpcUaClient init() {
        try {
            //identityProvider = new UsernameProvider("OPCUA", "Admin12345");
            //opcClient = OpcUaClient.create(endPointUrl,
            //        end ->
            //                end.stream()
            //                        .filter(e ->
            //                                e.getSecurityPolicyUri().equals(SecurityPolicy.None.getUri()))
            //                        .findFirst()
            //        , configBuilder ->
            //                configBuilder
            //                        .setApplicationName(LocalizedText.english("OpcUaClient"))
            //                        .setApplicationUri("urn:eclipse:milo:client")
            //                        .setIdentityProvider(identityProvider)
            //                        .setRequestTimeout(uint(5000))
            //
            //                        .build());
            //opcClient.connect().get();


            try { // 获取服务器端点
                if (StringUtils.isEmpty(user)) {
                    identityProvider = new AnonymousProvider();
                } else {
                    identityProvider = new UsernameProvider(user, password);
                }
                List<EndpointDescription> endpoints = DiscoveryClient.getEndpoints(endPointUrl).get();

                for (EndpointDescription ep : endpoints) {
                    log.info("服务端点: url={}, securityPolicy={}", ep.getEndpointUrl(), ep.getSecurityPolicyUri());
                }

                // 优先选择 Basic256 安全策略的端点，找不到则回退到无安全性的端点
                EndpointDescription endpointDescription = null;
                for (EndpointDescription ep : endpoints) {
                    if (ep.getSecurityPolicyUri().equals(SecurityPolicy.Basic256.getUri())) {
                        endpointDescription = ep;
                        break;
                    }
                }

                if (endpointDescription == null) {
                    for (EndpointDescription ep : endpoints) {
                        if (ep.getSecurityPolicyUri().equals(SecurityPolicy.None.getUri())) {
                            endpointDescription = ep;
                            break;
                        }
                    }
                }

                if (endpointDescription == null) {
                    log.error("找不到对应的端点");
                    return null;
                }

                // 加载证书
                KeyStoreLoader keyStoreLoader = new KeyStoreLoader().load();

                // 创建客户端配置
                OpcUaClientConfig clientConfig = OpcUaClientConfig.builder()
                        .setApplicationName(LocalizedText.english("GeCssOpcUaServer@EWS3_SVR"))
                        .setApplicationUri("urn:ews3_svr:GEIP:GeCssOpcUaServer")
                        .setEndpoint(endpointDescription)
                        .setKeyPair(keyStoreLoader.getKeyPair())
                        .setCertificate(keyStoreLoader.getCertificate())
                        .setCertificateValidator(new ClientCertificateValidator.InsecureValidator())
                        .setIdentityProvider(identityProvider)
                        .setRequestTimeout(UInteger.valueOf(5000))
                        .build();

                // 创建并连接客户端
                opcClient = OpcUaClient.create(clientConfig);

                opcClient.connect().get();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof UaException) {
                    UaException uaException = (UaException) e.getCause();
                    log.error("UaException: {} - {}", uaException.getStatusCode(), uaException.getMessage());
                } else {
                    log.error("Error: ", e);
                }
            } catch (Exception e) {
                log.error("Exception: ", e);
            }

            loadAddressList();

        } catch (Exception e) {
            log.error("连接异常", e);
        }
        return null;
    }

    /***
     * 初始化加载点位
     * @return
     */
    private void loadAddressList() {
        NodeId nodeId;
        for (String identifier : deviceParamListMap.keySet()) {
            try {
                if (dataType == 1) {
                    nodeId = new NodeId(namespaceIndex, Integer.parseInt(identifier));
                } else {
                    nodeId = new NodeId(namespaceIndex, identifier);
                }
                nodeIdParam.put(identifier, nodeId);
                nodeIdList.add(nodeId);
            } catch (Exception e) {
                log.error("【{}】点位加载异常", identifier, e);
            }
        }
        processData();
    }

    /***
     * 启动时同步采集所有点位
     * @return
     */
    @Override
    public boolean processData() {
        //开启新的线程
        new Thread(() -> {
            for (String identifier : nodeIdParam.keySet()) {
                try {
                    //读取节点数据
                    NodeId nodeId = nodeIdParam.get(identifier);
                    DataValue value = opcClient.readValue(0.0, TimestampsToReturn.Both, nodeId).get();
                    Object rawValue = value.getValue().getValue();
                    String valueResult;
                    if (rawValue instanceof Number) {
                        BigDecimal bd = new BigDecimal(rawValue.toString()).stripTrailingZeros();
                        valueResult = bd.toPlainString();
                    } else {
                        valueResult = rawValue.toString();
                    }
                    log.info("同步采集 ===================" + identifier + ": " + value.getValue().getValue() + "===================");
                    List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(identifier);
                    if (!CollectionUtils.isEmpty(deviceParamListMap)) {
                        for (DeviceMessage deviceMessage : deviceMessagesList) {
                            deviceMessage.setValue(valueResult);
                            sendMessage(deviceMessage);
                        }
                    }
                } catch (Exception e) {
                    log.error("【{}】点位读取异常", identifier, e);
                }
            }
        }).start();
        subscribeListener(opcClient, nodeIdParam, nodeIdList);
        return true;
    }

    /***
     * 订阅监听
     * @return
     */
    public void subscribeListener(OpcUaClient opcClient, Map<String, NodeId> nodeIdParam, List<NodeId> nodeIdList) {
        try {
            //创建订阅
            ManagedSubscription subscription = ManagedSubscription.create(opcClient);
            //添加订阅监听器，用于处理断线重连后的订阅问题
            opcClient.getSubscriptionManager().addSubscriptionListener(new SubscriptionListener(opcClient, nodeIdParam, nodeIdList));
            //监听
            List<ManagedDataItem> dataItemList = subscription.createDataItems(nodeIdList);
            for (ManagedDataItem managedDataItem : dataItemList) {
                managedDataItem.addDataValueListener((t) -> {
                    String identifier = managedDataItem.getNodeId().getIdentifier().toString();
                    Object rawVal = t.getValue().getValue();
                    String value;
                    if (rawVal instanceof Number) {
                        BigDecimal bd = new BigDecimal(rawVal.toString()).stripTrailingZeros();
                        value = bd.toPlainString();
                    } else {
                        value = rawVal != null ? rawVal.toString() : "";
                    }
                    log.info("===================" + identifier + ": " + value + "===================");
                    List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(identifier);
                    if (!CollectionUtils.isEmpty(deviceParamListMap)) {
                        for (DeviceMessage deviceMessage : deviceMessagesList) {
                            deviceMessage.setValue(value);
                            sendMessage(deviceMessage);
                        }
                    }
                });
            }
        } catch (Exception e) {
            log.error("订阅异常", e);
        }
    }


    @Override
    public void sendMessage(DeviceMessage dm) {
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }


    @Async
    @Override
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws Exception {
        commonDevice.feedback(message);
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        if (deviceMessage != null) {
            String outParamId = deviceMessage.getOutParamId();
            log.info("控制指令：===================" + outParamId + "+++++++++++++++++++" + value);
            NodeId nodeId = nodeIdParam.get(outParamId);
            NodeId serverNode = opcClient.getAddressSpace().getVariableNode(nodeId).getDataType();
            BuiltinDataType type = BuiltinDataType.fromNodeId(serverNode);
            DataValue nowValue = new DataValue(readVariant(type, value), null, null);
            log.info("控制参数=========点位：{}，控制值：{}，数据格式：{}", nodeId.getIdentifier(), nowValue.getValue(), type.getTypeId() + "--" + type.name());
            //写入节点数据
            StatusCode statusCode = opcClient.writeValue(nodeId, nowValue).join();
            log.info("控制结果=========点位：{}，控制值：{}，反馈：{}", outParamId, nowValue, statusCode);
            //采集
            if (statusCode.isGood()) {
                process(outParamId);
            }
        }
    }


    /***
     * 控制结束后读取点位
     * @return
     */
    public boolean process(String identifier) {
        NodeId nodeId = new NodeId(namespaceIndex, identifier);
        String valueResult;
        //读取节点数据
        try {
            DataValue value = opcClient.readValue(0.0, TimestampsToReturn.Both, nodeId).get();
            valueResult = String.valueOf(value.getValue().getValue());
            log.info("采集反馈%%%%%%%%%%%%%%%%%%" + identifier + ": " + value.getValue().getValue() + "%%%%%%%%%%%%%%%%%%");
            List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(identifier);
            if (!CollectionUtils.isEmpty(deviceParamListMap)) {
                for (DeviceMessage deviceMessage : deviceMessagesList) {
                    deviceMessage.setValue(valueResult);
                    sendMessage(deviceMessage);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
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
    public boolean processData(String... obj) throws Exception {
        return false;
    }

    /***
     * @Description
     * @param type 类型
     * @return
     * @throws
     */
    public Variant readVariant(BuiltinDataType type, String value) {
        Variant nowValue = null;
        switch (type.name()) {
            case "Int64":
                nowValue = new Variant(Integer.parseInt(value));
                break;
            case "Boolean":
                Boolean v = value.equals("1.0");
                nowValue = new Variant(v);
                break;
            case "Short":
                nowValue = new Variant(Short.parseShort(value));
                break;
            case "String":
                nowValue = new Variant(value);
                break;
            case "Float":
                nowValue = new Variant(Float.parseFloat(value));
                break;
            case "Double":
                nowValue = new Variant(Double.parseDouble(value));
                break;
            case "UByte":
                nowValue = new Variant(UByte.valueOf(value));
                break;
        }
        return nowValue;
    }

}
