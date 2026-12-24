/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.office.server.quota;

import com.codenameone.office.api.StorageFieldDto;
import com.codenameone.office.api.StorageProviderDto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/// The vendors an account can connect a bucket of its own from: the catalog the
/// clients render, as data, so a new vendor is a row here and no client change.
///
/// `kind` is how the bucket is spoken to: [#S3] (every S3-compatible service, R2
/// included once its token is turned into S3 keys), [#AZURE] or [#GCS].
/// Free-tier facts are stated only where they are certain; the rest say nothing.
final class StorageProviders {
    static final String S3 = "s3";
    static final String AZURE = "azure";
    static final String GCS = "gcs";
    static final String R2 = "r2";

    /// The template that opens Cloudflare's dashboard on a new account-owned API
    /// token with the "R2 storage" permission (`workers_r2`) set to edit, per
    /// Cloudflare's "account-owned token template" documentation.
    static final String R2_TOKEN_TEMPLATE = "https://dash.cloudflare.com/?to=/:account/api-tokens"
            + "&permissionGroupKeys=%5B%7B%22key%22%3A%22workers_r2%22%2C%22type%22%3A%22edit%22%7D%5D"
            + "&name=Quantum%20Office";

    /// One vendor.
    static final class Provider {
        final String id;
        final String name;
        final String kind;
        final String endpointTemplate;
        final String region;
        final List<StorageFieldDto> fields;
        final List<String> steps;
        final String signupUrl;
        final String keysUrl;
        final String freeTier;

        Provider(String id, String name, String kind, String endpointTemplate, String region,
                List<StorageFieldDto> fields, List<String> steps, String signupUrl, String keysUrl, String freeTier) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.endpointTemplate = endpointTemplate;
            this.region = region;
            this.fields = fields;
            this.steps = steps;
            this.signupUrl = signupUrl;
            this.keysUrl = keysUrl;
            this.freeTier = freeTier;
        }

        StorageProviderDto dto() {
            return new StorageProviderDto(id, name, endpointTemplate, region, fields, steps, signupUrl, keysUrl,
                    freeTier);
        }

        /// The endpoint for `region` and `account`, from the template.
        String endpoint(String regionValue, String account) {
            return endpointTemplate.replace("<region>", regionValue).replace("<account>", account);
        }
    }

    private static final List<Provider> ALL;

    static {
        List<Provider> all = new ArrayList<Provider>();
        all.add(new Provider(R2, "Cloudflare R2", S3, "https://<account>.r2.cloudflarestorage.com", "auto",
                fields(field("token", "API token", "secret", true, "", "The token Cloudflare shows once"),
                        field("accountId", "Account ID", "text", false, "",
                                "Needed when the token cannot list your accounts; it is in the dashboard URL"),
                        bucketField()),
                steps("Sign in to Cloudflare, or create a free account, at dash.cloudflare.com.",
                        "Open R2 Object Storage and enable R2 for the account.",
                        "Create an account API token with R2 storage edit permission (the token link opens it "
                                + "filled in), then create the token.",
                        "Copy the token, which Cloudflare shows only once, and paste it here. Paste your account ID "
                                + "too if connecting asks for it."),
                "https://dash.cloudflare.com/sign-up", R2_TOKEN_TEMPLATE,
                "10 GB-month of storage, 1 million Class A and 10 million Class B operations a month, "
                        + "and no charge for downloads"));
        all.add(s3("b2", "Backblaze B2", "https://s3.<region>.backblazeb2.com", "us-west-004",
                "Create a bucket and an application key in the Backblaze console; the bucket's endpoint shows the "
                        + "region (s3.<region>.backblazeb2.com).",
                "https://www.backblaze.com/sign-up/cloud-storage", "https://secure.backblaze.com/app_keys.htm"));
        all.add(s3("wasabi", "Wasabi", "https://s3.<region>.wasabisys.com", "us-east-1",
                "Create an access key in the Wasabi console under Access Keys.",
                "https://wasabi.com/", "https://console.wasabisys.com/"));
        all.add(s3("linode", "Akamai (Linode) Object Storage", "https://<region>.linodeobjects.com", "us-east-1",
                "Enable Object Storage in Cloud Manager and create an access key.",
                "https://login.linode.com/signup", "https://cloud.linode.com/object-storage/access-keys"));
        all.add(s3("aws", "Amazon S3", "https://s3.<region>.amazonaws.com", "us-east-1",
                "Create an IAM user with access to S3 and an access key for it.",
                "https://aws.amazon.com/", "https://console.aws.amazon.com/iam/home#/users"));
        all.add(new Provider("minio", "MinIO or another S3-compatible service", S3, "", "",
                fields(field("endpoint", "Endpoint", "text", true, "https://minio.example.com:9000",
                                "The service's S3 address"),
                        field("region", "Region", "text", false, "us-east-1", "Leave empty for us-east-1"),
                        bucketField(), accessKeyField(), secretKeyField()),
                steps("Create an access key with read and write access to buckets on your service.",
                        "Enter the service's S3 endpoint and the key here."),
                "https://min.io/", "", ""));
        all.add(new Provider(AZURE, "Azure Blob Storage", AZURE, "https://<account>.blob.core.windows.net", "",
                fields(field("accountName", "Storage account name", "text", true, "", ""),
                        field("accountKey", "Access key", "secret", true, "",
                                "Storage account > Security + networking > Access keys"),
                        field("bucket", "Container", "text", false, "quantum-office-...",
                                "Leave empty to create one"),
                        field("endpoint", "Endpoint", "text", false, "", "Only for a sovereign cloud or Azurite")),
                steps("Create a storage account in the Azure portal.",
                        "Copy its name and one of its access keys here."),
                "https://azure.microsoft.com/free/", "https://portal.azure.com/", ""));
        all.add(new Provider(GCS, "Google Cloud Storage", GCS, "https://storage.googleapis.com", "",
                fields(field("serviceAccountJson", "Service account key (JSON)", "textarea", true, "",
                                "A key of a service account with the Storage Admin role"),
                        bucketField(), field("project", "Project ID", "text", false, "",
                                "Leave empty to use the key's project")),
                steps("Create a service account with the Storage Admin role in the Google Cloud console.",
                        "Add a JSON key to it and paste the whole file here."),
                "https://cloud.google.com/free", "https://console.cloud.google.com/iam-admin/serviceaccounts", ""));
        ALL = Collections.unmodifiableList(all);
    }

    private StorageProviders() {
    }

    private static Provider s3(String id, String name, String template, String regionHint, String keyStep,
            String signup, String keys) {
        return new Provider(id, name, S3, template, "",
                fields(field("region", "Region", "text", true, regionHint, "Where the bucket is"), bucketField(),
                        accessKeyField(), secretKeyField()),
                steps("Create an account, or sign in, at " + signup, keyStep,
                        "Enter the region and the key here; the bucket is created when it is missing."),
                signup, keys, "");
    }

    private static StorageFieldDto bucketField() {
        return field("bucket", "Bucket", "text", false, "quantum-office-...", "Leave empty to create one");
    }

    private static StorageFieldDto accessKeyField() {
        return field("accessKey", "Access key ID", "text", true, "", "");
    }

    private static StorageFieldDto secretKeyField() {
        return field("secretKey", "Secret access key", "secret", true, "", "");
    }

    private static StorageFieldDto field(String name, String label, String kind, boolean required, String placeholder,
            String help) {
        return new StorageFieldDto(name, label, kind, required, placeholder, help);
    }

    private static List<StorageFieldDto> fields(StorageFieldDto... f) {
        return Collections.unmodifiableList(Arrays.asList(f));
    }

    private static List<String> steps(String... s) {
        return Collections.unmodifiableList(Arrays.asList(s));
    }

    /// Every vendor, in the order the clients show them.
    static List<Provider> all() {
        return ALL;
    }

    /// The vendor `id` names, or null.
    static Provider find(String id) {
        for (Provider p : ALL) {
            if (p.id.equals(id)) {
                return p;
            }
        }
        return null;
    }

    /// The catalog as the clients receive it.
    static List<StorageProviderDto> dtos() {
        List<StorageProviderDto> out = new ArrayList<StorageProviderDto>();
        for (Provider p : ALL) {
            out.add(p.dto());
        }
        return out;
    }
}
