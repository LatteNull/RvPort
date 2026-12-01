package cn.rvport.backend.source.baseline;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(prefix="rvport.worker",name="enabled",havingValue="true")
public class SourceAnalysisChainScheduler {
    private final SourceAnalysisChainRepository chains;
    private final SourceAnalysisChainService service;
    public SourceAnalysisChainScheduler(SourceAnalysisChainRepository chains,SourceAnalysisChainService service) {this.chains=chains;this.service=service;}
    @Scheduled(initialDelay=10000,fixedDelay=5000)
    public void advance() {
        for(var chain:chains.pending())try {service.advance(chain.projectId(),chain.id());}
        catch(RuntimeException ex) {LoggerFactory.getLogger(getClass()).warn("Source chain deferred id={} failureType={}",chain.id(),ex.getClass().getSimpleName());}
    }
}
