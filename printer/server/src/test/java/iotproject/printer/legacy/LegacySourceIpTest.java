package iotproject.printer.legacy;

import iotproject.printer.jobs.PrintJobRepository;
import iotproject.printer.render.LegacyEscPosRenderer;
import iotproject.printer.render.PrinterDriverRenderer;
import iotproject.printer.tunnel.TunnelGateway;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.nio.charset.Charset;
import java.util.*;
import java.util.concurrent.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LegacySourceIpTest {
    @Test void safelyStoresAndDiscardsPayloadContainingNul() throws Exception {
        var jobs=mock(PrintJobRepository.class);
        UUID id=UUID.randomUUID();
        when(jobs.createLegacyJob(anyString(),anyMap(),anyString())).thenReturn(id);
        var receiver=receiver(jobs);
        try(var listener=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
            var sender=new Socket("127.0.0.1",listener.getLocalPort());var accepted=listener.accept()) {
            var method=LegacyTcpReceiver.class.getDeclaredMethod("handle",Socket.class);method.setAccessible(true);
            var handling=CompletableFuture.runAsync(()->{
                try {method.invoke(receiver,accepted);}catch(Exception e){throw new CompletionException(e);}
            });
            String raw="bad"+(char)0+"payload";
            sender.getOutputStream().write(raw.getBytes(Charset.forName("GBK")));sender.shutdownOutput();
            handling.get(3,TimeUnit.SECONDS);
            verify(jobs).createLegacyJob(eq("bad\\u0000payload"),argThat(data->data.toString().contains("validationErrors")),eq("127.0.0.1"));
            verify(jobs).markDiscarded(eq(id),contains("包含非法字符"));
            verify(jobs,never()).markRendered(any(),any(),any());
        } finally {receiver.stop();}
    }

    @Test void persistsActualTcpPeerForBothTerminationModes() throws Exception {
        for(boolean addressLine: List.of(true,false)) {
            var jobs=mock(PrintJobRepository.class);
            UUID id=UUID.randomUUID();
            when(jobs.createLegacyJob(anyString(),anyMap(),anyString())).thenReturn(id);
            var receiver=receiver(jobs);
            try(var listener=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
                var sender=new Socket("127.0.0.1",listener.getLocalPort());var accepted=listener.accept()) {
                var method=LegacyTcpReceiver.class.getDeclaredMethod("handle",Socket.class);method.setAccessible(true);
                var handling=CompletableFuture.runAsync(()->{
                    try {method.invoke(receiver,accepted);}catch(Exception e){throw new CompletionException(e);}
                });
                String raw="往来单位:测试客户\n清单号:XS001\n品名 数量\n测试商品 1\n合计金额:0\n"+(addressLine?"地址:测试\n":"");
                sender.getOutputStream().write(raw.getBytes(Charset.forName("GBK")));sender.shutdownOutput();
                handling.get(3,TimeUnit.SECONDS);
                verify(jobs).createLegacyJob(eq(raw.stripTrailing()),argThat(data->data.get("customer").equals("测试客户")),eq("127.0.0.1"));
                if(addressLine) {
                    verify(jobs,timeout(3000)).markAutomaticPrintSending(eq(id),eq(new byte[]{2}),anyString());
                    verify(jobs,timeout(3000)).markAutomaticPrintSent(id);
                }
                else verify(jobs).markDiscarded(eq(id),contains("缺少地址"));
            } finally {receiver.stop();}
        }
    }
    @Test void recordsAutomaticDeliveryFailureReasonAndDoesNotRetry() throws Exception {
        var jobs = mock(PrintJobRepository.class);
        UUID id = UUID.randomUUID();
        when(jobs.createLegacyJob(anyString(), anyMap(), anyString())).thenReturn(id);
        var receiptRenderer = mock(LegacyEscPosRenderer.class);
        var driverRenderer = mock(PrinterDriverRenderer.class);
        var tunnel = mock(TunnelGateway.class);
        when(receiptRenderer.renderReceiptPreview(anyString(), any(), eq(true))).thenReturn(new byte[]{1});
        when(driverRenderer.render(any(byte[].class))).thenReturn(new byte[]{2});
        doThrow(new java.io.IOException("Target connection rejected: REFUSED"))
                .when(tunnel).sendRawToMappedPort("qingliu-esp8266",9100,new byte[]{2});
        var receiver = new LegacyTcpReceiver(jobs, new LegacyReceiptPreprocessor(new LegacyInvoiceParser()),
                receiptRenderer, driverRenderer, tunnel, "qingliu-esp8266", 9100, 0, "127.0.0.1");
        try(var listener=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
            var sender=new Socket("127.0.0.1",listener.getLocalPort());var accepted=listener.accept()) {
            var method=LegacyTcpReceiver.class.getDeclaredMethod("handle",Socket.class);method.setAccessible(true);
            var handling=CompletableFuture.runAsync(()->{
                try {method.invoke(receiver,accepted);}catch(Exception e){throw new CompletionException(e);}
            });
            String raw="往来单位:测试客户\n清单号:XS007\n品名 数量\n测试商品 1\n合计金额:1.00\n地址:测试地址\n";
            sender.getOutputStream().write(raw.getBytes(Charset.forName("GBK")));sender.shutdownOutput();
            handling.get(3,TimeUnit.SECONDS);
            verify(jobs,timeout(3000)).markAutomaticPrintFailed(eq(id),eq("PRINTER_UNREACHABLE"),contains("REFUSED"));
            verify(tunnel,timeout(3000).times(1)).sendRawToMappedPort("qingliu-esp8266",9100,new byte[]{2});
        } finally { receiver.stop(); }
    }

    private LegacyTcpReceiver receiver(PrintJobRepository jobs) throws Exception {
        var receiptRenderer = mock(LegacyEscPosRenderer.class);
        var driverRenderer = mock(PrinterDriverRenderer.class);
        var tunnel = mock(TunnelGateway.class);
        when(receiptRenderer.renderReceiptPreview(anyString(), any(), eq(true))).thenReturn(new byte[]{1});
        when(driverRenderer.render(any(byte[].class))).thenReturn(new byte[]{2});
        return new LegacyTcpReceiver(jobs, new LegacyReceiptPreprocessor(new LegacyInvoiceParser()),
                receiptRenderer, driverRenderer, tunnel, "qingliu-esp8266", 9100, 0, "127.0.0.1");
    }
}
