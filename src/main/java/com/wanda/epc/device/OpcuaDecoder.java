package com.wanda.epc.device;


import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.api.identity.AnonymousProvider;
import org.eclipse.milo.opcua.sdk.client.api.identity.IdentityProvider;
import org.eclipse.milo.opcua.sdk.client.api.subscriptions.UaSubscription;
import org.eclipse.milo.opcua.sdk.client.api.subscriptions.UaSubscriptionManager;
import org.eclipse.milo.opcua.stack.core.AttributeId;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.*;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UInteger;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MonitoringMode;
import org.eclipse.milo.opcua.stack.core.types.enumerated.TimestampsToReturn;
import org.eclipse.milo.opcua.stack.core.types.structured.MonitoredItemCreateRequest;
import org.eclipse.milo.opcua.stack.core.types.structured.MonitoringParameters;
import org.eclipse.milo.opcua.stack.core.types.structured.ReadValueId;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.Unsigned.uint;

@Service
public class OpcuaDecoder {

    private static String userName = "admin";

    private static String passWord = "admin";


    /**
     * 端点URL
     */
    private static String endPointUrl = "opc.tcp://127.0.0.1:49320";

    /**
     * 身份验证
     */
    private static IdentityProvider identityProvider ;

    private static OpcUaClient opcClient;


//    private static final OpcClient clientExample = new OpcClient() {
//        @Override
//        public void run(OpcUaClient client, CompletableFuture<OpcUaClient> future) throws Exception {
//
//        }
//    } ;

    public static void read() throws UaException, ExecutionException, InterruptedException {

        identityProvider = new AnonymousProvider();
//        identityProvider = new UsernameProvider(userName,passWord);
        opcClient = OpcUaClient.create(endPointUrl,
                end ->
                        end.stream()
                                .filter(e -> e.getSecurityPolicyUri().equals(SecurityPolicy.None.getUri()))
                                .findFirst()
                ,configBuilder ->
                        configBuilder
                                .setApplicationName(LocalizedText.english("OpcUaClient"))
                                .setApplicationUri("urn:eclipse:milo:client")
                                .setIdentityProvider(identityProvider)
                                .setRequestTimeout(uint(5000))
                                .build());
        opcClient.connect().get();
        //namespaceIndex 名称空间索引
        //identifier 标识符
        int namespaceIndex = 2;
        String identifier = "Channel1.227.BinaryInput_3.PresentValue";
//        String identifier1 = "Channel1.227.BinaryInput.3.PresentValue";
        NodeId nodeId = new NodeId(namespaceIndex,identifier);
        //读取节点数据
        DataValue value = opcClient.readValue(0.0, TimestampsToReturn.Neither, nodeId).get();
//        DataValue value1 = opcClient.readValue(0.0, TimestampsToReturn.Neither, nodeId1).get();
        //标识符
        System.out.println("读取数据");
        System.out.println(identifier + ": " + String.valueOf(value.getValue().getValue()));
    }
}
