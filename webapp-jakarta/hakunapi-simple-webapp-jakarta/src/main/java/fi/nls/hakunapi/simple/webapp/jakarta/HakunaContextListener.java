package fi.nls.hakunapi.simple.webapp.jakarta;

import jakarta.servlet.annotation.WebListener;

import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.dispatcher.jakarta.ServiceContextListener;
import fi.nls.hakunapi.simple.servlet.jakarta.FeaturesApiExtension;

@WebListener
public class HakunaContextListener extends ServiceContextListener {

    @Override
    protected ApiExtension createFeaturesExtension(boolean htmlEnabled) {
        return new FeaturesApiExtension(htmlEnabled);
    }

}
