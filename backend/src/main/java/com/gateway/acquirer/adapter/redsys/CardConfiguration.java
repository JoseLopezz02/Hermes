package com.gateway.acquirer.adapter.redsys;


import com.gateway.acquirer.application.AcquirerAnswer;

public sealed interface CardConfiguration {

    record ThreeDSecure(String protocolVersion, String threeDSServerTransID) implements CardConfiguration {}

    record Stopped(AcquirerAnswer.Rejected answer) implements CardConfiguration {}
}