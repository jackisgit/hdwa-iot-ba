package com.wanda.epc.device;

import lombok.extern.slf4j.Slf4j;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.api.subscriptions.UaSubscription;
import org.eclipse.milo.opcua.sdk.client.api.subscriptions.UaSubscriptionManager;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.types.builtin.DateTime;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import java.util.List;
import java.util.Map;


/**
 * @author liurs
 */
@Slf4j
public class SubscriptionListener implements UaSubscriptionManager.SubscriptionListener {

    private OpcUaClient client;

    private Map<String, NodeId> nodeIdParam;

    private List<NodeId> nodeIdList;

    public SubscriptionListener(OpcUaClient client, Map<String, NodeId> nodeIdParam, List<NodeId> nodeIdList) {
        this.client=client;
        this.nodeIdParam=nodeIdParam;
        this.nodeIdList=nodeIdList;
    }

    @Override
    public void onKeepAlive(UaSubscription subscription, DateTime publishTime) {
        log.info("onKeepAlive");
    }

    @Override
    public void onStatusChanged(UaSubscription subscription, StatusCode status) {
        log.info("onStatusChanged");
    }

    @Override
    public void onPublishFailure(UaException exception) {
        log.info("onPublishFailure");
    }

    @Override
    public void onNotificationDataLost(UaSubscription subscription) {
        log.info("onNotificationDataLost");
    }

    /**
     * 重连时 尝试恢复之前的订阅失败时 会调用此方法
     * @param uaSubscription 订阅
     * @param statusCode 状态
     */
    @Override
    public void onSubscriptionTransferFailed(UaSubscription uaSubscription, StatusCode statusCode) {
        OpcUaCommunication communication = new OpcUaCommunication();
        log.info("开始重新订阅");
        //在回调方法中重新订阅
        communication.subscribeListener(client, nodeIdParam, nodeIdList);
    }
}

