locals {
  # ServiceAccount → 역할 (Pod Identity). EBS CSI 는 애드온에 붙인다
  pod_roles = {
    auth-service                 = { namespace = "commerce", role = "orderly-ses" }
    product-service              = { namespace = "commerce", role = "orderly-images" }
    observability-storage        = { namespace = "commerce", role = "orderly-observability" }
    external-secrets             = { namespace = "commerce", role = "orderly-external-secrets" }
    aws-load-balancer-controller = { namespace = "kube-system", role = "orderly-lbc" }
  }

  roles = toset(concat(["orderly-cluster", "orderly-node", "orderly-ebs-csi"], [for r in local.pod_roles : r.role]))
}

# 하나라도 없으면 아무것도 만들기 전에 멈춘다
data "aws_iam_role" "this" {
  for_each = local.roles
  name     = each.value
}

resource "aws_eks_cluster" "this" {
  name     = var.cluster_name
  version  = var.kubernetes_version
  role_arn = data.aws_iam_role.this["orderly-cluster"].arn

  # 네트워크 애드온은 아래에서 직접 넣는다 (EKS 가 따로 깐 것과 겹치지 않게)
  bootstrap_self_managed_addons = false

  access_config {
    authentication_mode = "API"
    # apply 를 실행한 IAM 사용자가 kubectl 관리자가 된다
    bootstrap_cluster_creator_admin_permissions = true
  }

  upgrade_policy {
    support_type = "STANDARD"
  }

  vpc_config {
    subnet_ids              = concat(aws_subnet.public[*].id, aws_subnet.private[*].id)
    endpoint_public_access  = true
    endpoint_private_access = true
  }
}

# 노드가 Ready 가 되려면 vpc-cni 가 먼저 있어야 한다
resource "aws_eks_addon" "before_nodes" {
  for_each = toset(["vpc-cni", "kube-proxy", "eks-pod-identity-agent"])

  cluster_name = aws_eks_cluster.this.name
  addon_name   = each.value
}

resource "aws_eks_node_group" "this" {
  cluster_name    = aws_eks_cluster.this.name
  node_group_name = "ng"
  node_role_arn   = data.aws_iam_role.this["orderly-node"].arn
  subnet_ids      = aws_subnet.public[*].id
  ami_type        = "AL2023_x86_64_STANDARD"
  instance_types  = [var.node_instance_type]
  disk_size       = 50

  scaling_config {
    desired_size = 2
    min_size     = 2
    max_size     = 3
  }

  # 만들 때는 인터넷 길이 먼저, 지울 때는 노드가 먼저
  depends_on = [aws_eks_addon.before_nodes, aws_route_table_association.public]
}

resource "aws_eks_addon" "coredns" {
  cluster_name = aws_eks_cluster.this.name
  addon_name   = "coredns"

  depends_on = [aws_eks_node_group.this]
}

resource "aws_eks_addon" "ebs_csi" {
  cluster_name = aws_eks_cluster.this.name
  addon_name   = "aws-ebs-csi-driver"

  pod_identity_association {
    role_arn        = data.aws_iam_role.this["orderly-ebs-csi"].arn
    service_account = "ebs-csi-controller-sa"
  }

  depends_on = [aws_eks_node_group.this]
}

resource "aws_eks_pod_identity_association" "this" {
  for_each = local.pod_roles

  cluster_name    = aws_eks_cluster.this.name
  namespace       = each.value.namespace
  service_account = each.key
  role_arn        = data.aws_iam_role.this[each.value.role].arn
}
