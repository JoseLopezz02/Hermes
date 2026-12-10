package com.github.joselopezz02.gateway.config;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;


@Component
public class TransactionalGatewayManager {

    //read comment from runLogged(), this function is expected to change based on the business logic
    public void runAfterCommit(Runnable task){

        if(task == null) return;

        if(TransactionSynchronizationManager.isActualTransactionActive() &&
                TransactionSynchronizationManager.isSynchronizationActive()){

            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            runLogged(task);
                        }
                    }

            );
        }else{
            //run the job immediately if there is no active transaction or synchronization
            runLogged(task);
        }

    }

    //pending to review based on pool thread configuration from the application

    private void runLogged(Runnable task) {
        try{
            task.run();
        }catch (RuntimeException e){
            // log on system log
        }
    }
}
