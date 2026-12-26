package fi.nls.hakunapi.simple.servlet.jakarta;

import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.operation.FunctionsMetadataOperation;
import fi.nls.hakunapi.core.operation.GetFeatureByIdOperation;
import fi.nls.hakunapi.core.operation.GetFeaturesOperation;
import fi.nls.hakunapi.core.operation.GetQueryablesOperation;
import fi.nls.hakunapi.core.operation.GetSchemaOperation;
import fi.nls.hakunapi.core.operation.OperationImpl;
import fi.nls.hakunapi.dispatcher.jakarta.FeaturesExtension;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.FunctionsMetadataImpl;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionItemByIdOperation;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionItemsOperation;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionQueryablesImpl;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionSchemaImpl;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetItemsOperation;

/**
 * The OGC API - Features operations as JAX-RS resources. Left out of a service that publishes no feature
 * collections, which then exposes neither the paths nor the conformance classes.
 */
public class FeaturesApiExtension extends FeaturesExtension {

    public FeaturesApiExtension(boolean htmlEnabled) {
        super(htmlEnabled);
    }

    @Override
    public List<OperationImpl> getOperations() {
        List<OperationImpl> operations = new ArrayList<>();
        operations.add(new OperationImpl(new GetFeatureByIdOperation(), GetCollectionItemByIdOperation.class));
        operations.add(new OperationImpl(new GetFeaturesOperation(), GetCollectionItemsOperation.class));
        operations.add(new OperationImpl(new GetSchemaOperation(), GetCollectionSchemaImpl.class));
        operations.add(new OperationImpl(new GetQueryablesOperation(), GetCollectionQueryablesImpl.class));
        operations.add(new OperationImpl(new FunctionsMetadataOperation(), FunctionsMetadataImpl.class));
        // Experimental
        operations.add(new OperationImpl(new GetFeaturesOperation(), GetItemsOperation.class));
        return operations;
    }

}
